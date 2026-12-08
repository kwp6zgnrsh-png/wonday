package com.wonday.insurance.premium;

import java.util.Optional;
import org.jspecify.annotations.Nullable;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankPremiumPaymentClient;
import com.wonday.insurance.banking.WonbankPremiumPaymentException;
import com.wonday.insurance.banking.WonbankPremiumPaymentResolutionClient;
import com.wonday.insurance.banking.WonbankPremiumPaymentResolutionResponse;
import com.wonday.insurance.banking.WonbankPremiumPaymentResponse;
import com.wonday.insurance.banking.WonbankPremiumTransactionQueryClient;
import com.wonday.insurance.banking.WonbankPremiumTransactionResponse;
import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;

/* kwp6zgnrsh */
@Service
class PremiumPaymentService {

	private final PremiumPaymentPreparationService preparations;
	private final WonbankPremiumPaymentClient payments;
	private final WonbankPremiumTransactionQueryClient queries;
	private final PremiumPaymentResultStore results;
	private final long retryAfterSeconds;
	private final WonbankPremiumPaymentResolutionClient resolutions;

	PremiumPaymentService(PremiumPaymentPreparationService preparations, WonbankPremiumPaymentClient payments,
		WonbankPremiumTransactionQueryClient queries, PremiumPaymentResultStore results,
		WonbankPremiumPaymentResolutionClient resolutions,
		@Value("${insurance.premium.confirmation-retry-seconds:30}") long retryAfterSeconds) {
		if (retryAfterSeconds < 1 || retryAfterSeconds > 3600) {
			throw new IllegalArgumentException("보험료 결과 재확인 간격은 1~3600초여야 합니다.");
		}

		this.preparations = preparations;
		this.payments = payments;
		this.queries = queries;
		this.results = results;
		this.resolutions = resolutions;
		this.retryAfterSeconds = retryAfterSeconds;
	}

	@Transactional(propagation = Propagation.NEVER)
	public PremiumBillView pay(long memberId, long contractId, int installmentNumber) {
		return payInternal(memberId, contractId, installmentNumber, null);
	}

	@Transactional(propagation = Propagation.NEVER)
	public PremiumBillView pay(long memberId, long contractId, int installmentNumber, long honeyAmount) {
		return payInternal(memberId, contractId, installmentNumber, honeyAmount);
	}

	private PremiumBillView payInternal(long memberId, long contractId, int installmentNumber, @Nullable Long honeyAmount) {
		PremiumBillView result = execute(prepare(memberId, contractId, installmentNumber, honeyAmount));
		if (!"READY".equals(result.status())) return result;
		// 시도 정리 후 한 번만 재개하며 최초 선택액은 그대로 전달한다.
		return execute(prepare(memberId, contractId, installmentNumber, honeyAmount));
	}

	private PremiumPaymentPlan prepare(long memberId, long contractId, int installmentNumber, @Nullable Long honeyAmount) {
		return honeyAmount == null ? preparations.prepare(memberId, contractId, installmentNumber)
			: preparations.prepare(memberId, contractId, installmentNumber, honeyAmount);
	}

	@Transactional(propagation = Propagation.NEVER)
	public Optional<PremiumBillView> payAutomatically(PremiumPaymentCandidate candidate) {
		Optional<PremiumPaymentPlan> prepared = preparations.prepareAutomatic(candidate);

		if (prepared.isEmpty()) {
			return Optional.empty();
		}

		// 준비 트랜잭션이 커밋된 뒤 원뱅킹을 호출한다.
		return Optional.of(execute(prepared.orElseThrow()));
	}

	@Transactional(propagation = Propagation.NEVER)
	public Optional<PremiumBillView> confirm(PremiumPaymentCandidate candidate) {
		Optional<PremiumPaymentPlan> prepared = preparations.prepareConfirmation(candidate);

		if (prepared.isEmpty()) {
			return Optional.empty();
		}

		// 현재 자동출금 설정과 관계없이 기존 요청의 결과를 확인한다.
		return Optional.of(execute(prepared.orElseThrow()));
	}

	@Transactional(propagation = Propagation.NEVER)
	public PremiumBillView executePrepared(PremiumPaymentPlan plan) {
		return execute(plan);
	}

	private PremiumBillView execute(PremiumPaymentPlan plan) {
		return switch (plan) {
			case PremiumPaymentPlan.AlreadyPaid paid -> paid.bill();

			case PremiumPaymentPlan.Waiting waiting -> waiting.bill();

			case Execute execution -> execution.recovery() ? recover(execution) : sendPayment(execution);
		};
	}

	private PremiumBillView recover(Execute plan) {
		Optional<WonbankPremiumTransactionResponse> found;

		try {
			found = queries.find(plan.request(), plan.sourceAccountRef());
		} catch (WonbankCommunicationException exception) {
			return defer(plan, communicationCode(exception));
		} catch (WonbankPremiumPaymentException exception) {
			return defer(plan, paymentCode(exception));
		}

		if (found.isPresent()) {
			return applyFoundTransaction(plan, found.get());
		}

		// 404는 실패 확정이 아니다.
		// 새 요청을 만들지 않고 원래 업무 키·금액·동의로 재전송한다.
		return sendPayment(plan);
	}

	private PremiumBillView sendPayment(Execute plan) {
		WonbankPremiumPaymentResponse response;

		try {
			response = payments.pay(plan.request(), plan.sourceAccountRef());
		} catch (WonbankCommunicationException exception) {
			return confirmAfterFailure(plan, communicationCode(exception));
		} catch (WonbankPremiumPaymentException exception) {
			return confirmAfterFailure(plan, paymentCode(exception));
		}

		// 로컬 저장 오류를 원격 수납 실패로 오인하지 않도록
		// 위 원격 호출의 catch 범위 밖에서 저장한다.
		return results.complete(plan, response);
	}

	private PremiumBillView confirmAfterFailure(Execute plan, String originalErrorCode) {
		Optional<WonbankPremiumTransactionResponse> found;

		try {
			found = queries.find(plan.request(), plan.sourceAccountRef());
		} catch (WonbankCommunicationException exception) {
			return defer(plan, communicationCode(exception));
		} catch (WonbankPremiumPaymentException exception) {
			return defer(plan, paymentCode(exception));
		}

		if (found.isPresent()) {
			return applyFoundTransaction(plan, found.get());
		}

		if ("WONBANK_PREMIUM_NOT_AUTHORIZED".equals(originalErrorCode) || "WONBANK_PREMIUM_CONFLICT".equals(
			originalErrorCode)) {
			return resolveRejectedAttempt(plan);
		}

		// 시간 초과나 통신 실패만으로 이전 시도를 종료하지 않는다.
		return defer(plan, originalErrorCode);
	}

	private PremiumBillView resolveRejectedAttempt(Execute plan) {
		WonbankPremiumPaymentResolutionResponse response;

		try {
			response = resolutions.resolve(plan.request(), plan.sourceAccountRef());
		} catch (WonbankCommunicationException exception) {
			return defer(plan, communicationCode(exception));
		} catch (WonbankPremiumPaymentException exception) {
			return defer(plan, paymentCode(exception));
		}

		// 원격 호출 오류 처리와 로컬 저장 오류 처리를 구분한다.
		return switch (response.status()) {
			case PAID -> results.complete(plan, response.payment());

			case RETRY_ALLOWED -> results.reopenAfterResolution(plan, response, retryAfterSeconds);
		};
	}

	private PremiumBillView applyFoundTransaction(Execute plan, WonbankPremiumTransactionResponse transaction) {
		return switch (transaction.status()) {
			case SUCCEEDED -> results.completeFromQuery(plan, transaction);

			case REQUESTED, PROCESSING -> defer(plan, "WONBANK_PREMIUM_PROCESSING");

			case FAILED -> defer(plan, "WONBANK_PREMIUM_FAILED");
		};
	}

	private PremiumBillView defer(Execute plan, String errorCode) {
		return results.defer(plan, errorCode, retryAfterSeconds);
	}

	private String communicationCode(WonbankCommunicationException exception) {
		return switch (exception.getReason()) {
			case NOT_CONFIGURED -> "WONBANK_NOT_CONFIGURED";

			case TIMEOUT -> "WONBANK_TIMEOUT";

			case TRANSPORT_ERROR -> "WONBANK_TRANSPORT_ERROR";

			case RESPONSE_TOO_LARGE -> "WONBANK_RESPONSE_TOO_LARGE";

			case INVALID_RESPONSE -> "INVALID_WONBANK_RESPONSE";

			case INTERRUPTED -> "WONBANK_INTERRUPTED";
		};
	}

	private String paymentCode(WonbankPremiumPaymentException exception) {
		return switch (exception.getReason()) {
			case AUTHENTICATION_FAILED -> "WONBANK_AUTHENTICATION_FAILED";

			case NOT_AUTHORIZED -> "WONBANK_PREMIUM_NOT_AUTHORIZED";

			case INVALID_REQUEST -> "WONBANK_PREMIUM_INVALID_REQUEST";

			case INSUFFICIENT_CASH -> "WONBANK_PREMIUM_INSUFFICIENT_CASH";
			case INSUFFICIENT_HONEY -> "WONBANK_PREMIUM_INSUFFICIENT_HONEY";
			case INSUFFICIENT_FUNDING -> "WONBANK_PREMIUM_INSUFFICIENT_FUNDING";
			case CONFLICT -> "WONBANK_PREMIUM_CONFLICT";

			case UNAVAILABLE -> "WONBANK_PREMIUM_UNAVAILABLE";
		};
	}
}