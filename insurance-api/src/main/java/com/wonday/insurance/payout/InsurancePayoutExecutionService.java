package com.wonday.insurance.payout;

import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankClaimPayoutClient;
import com.wonday.insurance.banking.WonbankClaimPayoutException;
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

	@Transactional(propagation = Propagation.NEVER)
	public InsurancePayoutExecutionResult executeApproved(long claimCaseId) {
		InsurancePayoutPlan plan = preparations.prepare(claimCaseId);

		if (plan instanceof InsurancePayoutPlan.AlreadyPaid paid) {
			return new InsurancePayoutExecutionResult(paid.payoutId(), Status.PAID);
		}

		if (plan instanceof InsurancePayoutPlan.Waiting waiting) {
			return new InsurancePayoutExecutionResult(waiting.payoutId(), Status.CONFIRMING);
		}

		if (!(plan instanceof Execute execute)) {
			throw new IllegalStateException("지급 준비 결과를 확인할 수 없습니다.");
		}

		if (execute.recovery()) {
			// 기존 요청의 성공 여부를 먼저 확인한다.
			return queryAndResolve(execute, true, "WONBANK_PAYOUT_NOT_FOUND");
		}

		return sendPayment(execute);
	}

	private InsurancePayoutExecutionResult sendPayment(Execute plan) {
		WonbankClaimPayoutResponse response;

		// 외부 통신 예외만 처리한다.
		// 아래 결과 저장의 DB 예외를 통신 실패로 바꾸지 않는다.
		try {
			response = payments.pay(plan.request(), plan.destinationAccountRef());
		} catch (WonbankClaimPayoutException exception) {
			return queryAndResolve(plan, false, paymentErrorCode(exception));
		} catch (WonbankCommunicationException exception) {
			if (Thread.currentThread().isInterrupted()) {
				return defer(plan, "WONBANK_PAYOUT_INTERRUPTED");
			}

			return queryAndResolve(plan, false, "WONBANK_PAYOUT_UNAVAILABLE");
		}

		return complete(plan, response);
	}

	private InsurancePayoutExecutionResult queryAndResolve(Execute plan, boolean resendIfMissing,
		String missingErrorCode) {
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
			if (resendIfMissing) {
				// 지급 ID·회원·동의·금액을 변경하지 않고 재전송한다.
				return sendPayment(plan);
			}

			// 이번 POST 결과를 아직 확인하지 못했다.
			// 같은 실행 안에서 POST를 반복하지 않는다.
			return defer(plan, missingErrorCode);
		}

		WonbankClaimPayoutTransactionResponse transaction = found.orElseThrow();

		return switch (transaction.status()) {
			case SUCCEEDED -> complete(plan, transaction.toPaymentResponse(plan.request().payoutId()));

			case REQUESTED, PROCESSING -> defer(plan, "WONBANK_PAYOUT_PROCESSING");

			case FAILED -> defer(plan, "WONBANK_PAYOUT_FAILED");
		};
	}

	private InsurancePayoutExecutionResult complete(Execute plan, WonbankClaimPayoutResponse response) {
		boolean applied = results.complete(plan, response);

		// 선점을 잃었다면 다른 작업자가 저장한 최신 결과를
		// 후속 조회에서 확인하도록 보수적으로 반환한다.
		return new InsurancePayoutExecutionResult(plan.payoutId(), applied ? Status.PAID : Status.CONFIRMING);
	}

	private InsurancePayoutExecutionResult defer(Execute plan, String errorCode) {
		results.defer(plan, errorCode, RETRY_AFTER_SECONDS);

		return new InsurancePayoutExecutionResult(plan.payoutId(), Status.CONFIRMING);
	}

	private String paymentErrorCode(WonbankClaimPayoutException exception) {
		return "WONBANK_PAYOUT_" + Objects.requireNonNull(exception.getReason()).name();
	}
}