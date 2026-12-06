package com.wonday.insurance.banking;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/* kwp6zgnrsh */
public record WonbankClaimPayoutResolutionResponse(long payoutId, long attemptNumber, Status status,
												   @Nullable Long nextAttemptNumber,
												   @Nullable WonbankClaimPayoutResponse payment) {

	/* kwp6zgnrsh */
	public enum Status {
		PAID, RETRY_ALLOWED
	}

	public WonbankClaimPayoutResolutionResponse {
		if (payoutId <= 0 || attemptNumber <= 0) {
			throw new IllegalArgumentException("정리 결과의 지급 ID와 시도 번호가 올바르지 않습니다.");
		}

		Objects.requireNonNull(status, "지급 시도 정리 상태가 필요합니다.");

		if (status == Status.PAID) {
			if (payment == null || nextAttemptNumber != null) {
				throw new IllegalArgumentException("지급 완료 결과에는 성공 거래만 포함해야 합니다.");
			}

			if (payment.payoutId() != payoutId) {
				throw new IllegalArgumentException("성공 거래의 지급 ID가 일치하지 않습니다.");
			}
		} else {
			if (payment != null || nextAttemptNumber == null || attemptNumber == Long.MAX_VALUE
				|| nextAttemptNumber.longValue() != attemptNumber + 1L) {

				throw new IllegalArgumentException("재시도 허용 결과에는 바로 다음 시도 번호가 필요합니다.");
			}
		}
	}

	@Override
	public String toString() {
		return "WonbankClaimPayoutResolutionResponse[REDACTED]";
	}
}