package com.wonday.wonbankapi.payout.dto;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

public record ClaimPayoutResolutionResponse(long payoutId, long attemptNumber, Status status,
											@Nullable Long nextAttemptNumber, @Nullable ClaimPayoutResponse payment) {

	public enum Status {
		PAID, RETRY_ALLOWED
	}

	public ClaimPayoutResolutionResponse {
		if (payoutId <= 0 || attemptNumber <= 0) {
			throw new IllegalArgumentException("유효한 지급 ID와 시도 번호가 필요합니다.");
		}

		Objects.requireNonNull(status, "지급 시도 정리 상태가 필요합니다.");

		if (status == Status.PAID) {
			if (payment == null || nextAttemptNumber != null || payment.payoutId() != payoutId) {

				throw new IllegalArgumentException("지급 완료 응답에는 해당 지급 건의 성공 결과가 필요합니다.");
			}
		} else {
			if (payment != null || nextAttemptNumber == null || attemptNumber == Long.MAX_VALUE
				|| nextAttemptNumber.longValue() != attemptNumber + 1L) {

				throw new IllegalArgumentException("재시도 허용 응답에는 바로 다음 시도 번호가 필요합니다.");
			}
		}
	}

	public static ClaimPayoutResolutionResponse paid(ClaimPayoutRequest request, ClaimPayoutResponse payment) {
		return new ClaimPayoutResolutionResponse(request.payoutId(), request.attemptNumber(), Status.PAID, null,
			payment);
	}

	public static ClaimPayoutResolutionResponse retryAllowed(ClaimPayoutRequest request, long nextAttemptNumber) {
		return new ClaimPayoutResolutionResponse(request.payoutId(), request.attemptNumber(), Status.RETRY_ALLOWED,
			nextAttemptNumber, null);
	}

	@Override
	public String toString() {
		return "ClaimPayoutResolutionResponse[REDACTED]";
	}
}