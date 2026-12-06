package com.wonday.wonbankapi.premium.dto;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

public record PremiumPaymentResolutionResponse(
	long contractId,
	long installmentNumber,
	long attemptNumber,
	Status status,
	@Nullable Long nextAttemptNumber,
	@Nullable PremiumPaymentResponse payment
) {

	public enum Status {
		PAID,
		RETRY_ALLOWED
	}

	public PremiumPaymentResolutionResponse {
		if (contractId <= 0
			|| installmentNumber <= 0
			|| attemptNumber <= 0) {
			throw new IllegalArgumentException(
				"올바른 계약·회차·출금 시도 번호가 필요합니다."
			);
		}

		Objects.requireNonNull(status, "출금 시도 정리 결과가 필요합니다.");

		if (status == Status.PAID) {
			if (payment == null || nextAttemptNumber != null) {
				throw new IllegalArgumentException(
					"납부 완료 결과에는 기존 성공 거래가 필요합니다."
				);
			}

			if (payment.contractId() != contractId
				|| payment.installmentNumber() != installmentNumber) {
				throw new IllegalArgumentException(
					"성공 거래의 계약과 회차가 일치하지 않습니다."
				);
			}
		} else {
			if (payment != null
				|| nextAttemptNumber == null
				|| nextAttemptNumber <= attemptNumber
				|| nextAttemptNumber - attemptNumber != 1L) {
				throw new IllegalArgumentException(
					"재시도 허용 결과에는 바로 다음 시도 번호가 필요합니다."
				);
			}
		}
	}

	public static PremiumPaymentResolutionResponse paid(
		PremiumPaymentRequest request,
		PremiumPaymentResponse payment
	) {
		return new PremiumPaymentResolutionResponse(
			request.contractId(),
			request.installmentNumber(),
			request.attemptNumber(),
			Status.PAID,
			null,
			payment
		);
	}

	public static PremiumPaymentResolutionResponse retryAllowed(
		PremiumPaymentRequest request,
		long nextAttemptNumber
	) {
		return new PremiumPaymentResolutionResponse(
			request.contractId(),
			request.installmentNumber(),
			request.attemptNumber(),
			Status.RETRY_ALLOWED,
			nextAttemptNumber,
			null
		);
	}

	@Override
	public String toString() {
		return "PremiumPaymentResolutionResponse[REDACTED]";
	}
}