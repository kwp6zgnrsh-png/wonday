package com.wonday.insurance.payout;

import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankClaimPayoutClient;
import com.wonday.insurance.banking.WonbankClaimPayoutException;
import com.wonday.insurance.banking.WonbankClaimPayoutResolutionClient;
import com.wonday.insurance.banking.WonbankClaimPayoutResolutionResponse;
import com.wonday.insurance.banking.WonbankClaimPayoutResponse;
import com.wonday.insurance.banking.WonbankClaimPayoutTransactionQueryClient;
import com.wonday.insurance.banking.WonbankClaimPayoutTransactionResponse;
import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.payout.InsurancePayoutExecutionResult.Status;
import com.wonday.insurance.payout.InsurancePayoutPlan.Execute;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class InsurancePayoutExecutionService {

	private static final long RETRY_AFTER_SECONDS = 30L;

	private final InsurancePayoutPreparationService preparations;
	private final WonbankClaimPayoutClient payments;
	private final WonbankClaimPayoutTransactionQueryClient queries;
	private final InsurancePayoutResultStore results;
	private final WonbankClaimPayoutResolutionClient resolutions;

	@Transactional(propagation = Propagation.NEVER)
	public InsurancePayoutExecutionResult executeApproved(long claimCaseId) {
		InsurancePayoutPlan plan = preparations.prepare(claimCaseId);

		if (plan instanceof InsurancePayoutPlan.AlreadyPaid paid) {
			return new InsurancePayoutExecutionResult(paid.payoutId(), Status.PAID);
		}

		if (plan instanceof InsurancePayoutPlan.Waiting waiting) {
			return pending(waiting.payoutId());
		}

		if (!(plan instanceof Execute execute)) {
			throw new IllegalStateException("지급 준비 결과를 확인할 수 없습니다.");
		}

		if (execute.recovery()) {
			return queryAndResolve(execute, true, false, "WONBANK_PAYOUT_NOT_FOUND");
		}

		return sendPayment(execute);
	}

	private InsurancePayoutExecutionResult sendPayment(Execute plan) {
		WonbankClaimPayoutResponse response;

		try {
			response = payments.pay(plan.request(), plan.destinationAccountRef());
		} catch (WonbankClaimPayoutException exception) {
			boolean resolveIfMissing = switch (exception.getReason()) {
				case NOT_AUTHORIZED, CONFLICT -> true;
				default -> false;
			};

			return queryAndResolve(plan, false, resolveIfMissing, paymentErrorCode(exception));
		} catch (WonbankCommunicationException exception) {
			if (Thread.currentThread().isInterrupted()) {
				return defer(plan, "WONBANK_PAYOUT_INTERRUPTED");
			}

			return queryAndResolve(plan, false, false, "WONBANK_PAYOUT_UNAVAILABLE");
		}

		// DB 保存 실패를 외부 통신 실패로 처리하지 않도록
		// 결과 저장은 위 예외 처리 범위 밖에서 실행한다.
		return complete(plan, response);
	}

	private InsurancePayoutExecutionResult queryAndResolve(Execute plan, boolean resendIfMissing,
		boolean resolveIfMissing, String missingErrorCode) {
		Optional<WonbankClaimPayoutTransactionResponse> found;

		try {
			found = queries.find(plan.request(), plan.destinationAccountRef());
		} catch (WonbankClaimPayoutException exception) {
			return defer(plan, paymentErrorCode(exception));
		} catch (WonbankCommunicationException exception) {
			return defer(plan, Thread.currentThread().isInterrupted() ? "WONBANK_PAYOUT_INTERRUPTED" :
				"WONBANK_PAYOUT_QUERY_UNAVAILABLE");
		}

		if (found.isEmpty()) {
			if (resolveIfMissing) {
				return resolvePreviousAttempt(plan);
			}

			if (resendIfMissing) {
				// 결과가 불명확하면 기존 시도와 요청을 그대로 재사용한다.
				return sendPayment(plan);
			}

			return defer(plan, missingErrorCode);
		}

		WonbankClaimPayoutTransactionResponse transaction = found.orElseThrow();

		return switch (transaction.status()) {
			case SUCCEEDED -> complete(plan, transaction.toPaymentResponse(plan.request().payoutId()));

			case REQUESTED, PROCESSING -> defer(plan, "WONBANK_PAYOUT_PROCESSING");

			case FAILED -> defer(plan, "WONBANK_PAYOUT_FAILED");
		};
	}

	private InsurancePayoutExecutionResult resolvePreviousAttempt(Execute plan) {
		WonbankClaimPayoutResolutionResponse resolution;

		try {
			resolution = resolutions.resolve(plan.request(), plan.destinationAccountRef());
		} catch (WonbankClaimPayoutException exception) {
			return defer(plan, paymentErrorCode(exception));
		} catch (WonbankCommunicationException exception) {
			return defer(plan, Thread.currentThread().isInterrupted() ? "WONBANK_PAYOUT_INTERRUPTED" :
				"WONBANK_PAYOUT_RESOLUTION_UNAVAILABLE");
		}

		if (resolution.status() == WonbankClaimPayoutResolutionResponse.Status.PAID) {

			return complete(plan, Objects.requireNonNull(resolution.payment(), "정리 결과의 성공 거래가 필요합니다."));
		}

		// 원뱅킹의 차단이 확인된 경우에만 READY로 되돌린다.
		// 저장 실패 시 기존 CONFIRMING 상태가 유지된다.
		results.allowNextAttempt(plan, resolution);

		// 새 지급은 다음 배치에서 현재 계좌·동의를 읽어 시작한다.
		return pending(plan.payoutId());
	}

	private InsurancePayoutExecutionResult complete(Execute plan, WonbankClaimPayoutResponse response) {
		boolean applied = results.complete(plan, response);

		return new InsurancePayoutExecutionResult(plan.payoutId(), applied ? Status.PAID : Status.CONFIRMING);
	}

	private InsurancePayoutExecutionResult defer(Execute plan, String errorCode) {
		results.defer(plan, errorCode, RETRY_AFTER_SECONDS);

		return pending(plan.payoutId());
	}

	private InsurancePayoutExecutionResult pending(long payoutId) {
		return new InsurancePayoutExecutionResult(payoutId, Status.CONFIRMING);
	}

	private String paymentErrorCode(WonbankClaimPayoutException exception) {
		return "WONBANK_PAYOUT_" + Objects.requireNonNull(exception.getReason()).name();
	}
}