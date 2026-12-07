package com.wonday.farm.banking.salary.dto;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/* kwp6zgnrsh */
public record WonbankSalaryPaymentResolution(long workAssignmentId, long attemptNumber, Status status,
											 @Nullable Long nextAttemptNumber,
											 @Nullable WonbankSalaryPaymentResult payment) {

	public enum Status {
		PAID, RETRY_ALLOWED
	}

	public WonbankSalaryPaymentResolution {
		if (workAssignmentId <= 0 || attemptNumber <= 0) {
			throw new IllegalArgumentException("근로배정 ID와 시도 번호는 양수여야 합니다.");
		}

		Objects.requireNonNull(status, "지급 시도 정리 상태가 필요합니다.");

		if (status == Status.PAID) {
			if (payment == null || nextAttemptNumber != null || payment.workAssignmentId() != workAssignmentId) {
				throw new IllegalArgumentException("지급 완료 결과를 확인해 주세요.");
			}
		} else {
			if (payment != null || nextAttemptNumber == null || attemptNumber == Long.MAX_VALUE
				|| nextAttemptNumber.longValue() != attemptNumber + 1L) {
				throw new IllegalArgumentException("다음 지급 시도 번호를 확인해 주세요.");
			}
		}
	}

	@Override
	public String toString() {
		return "WonbankSalaryPaymentResolution[REDACTED]";
	}
}