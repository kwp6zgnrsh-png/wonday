package com.wonday.wonbankapi.salary.dto;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/* kwp6zgnrsh */
public record SalaryPaymentResolutionResponse(long workAssignmentId, long attemptNumber, Status status,
											  @Nullable Long nextAttemptNumber,
											  @Nullable SalaryPaymentResponse payment) {

	public enum Status {
		PAID, RETRY_ALLOWED
	}

	public SalaryPaymentResolutionResponse {
		if (workAssignmentId <= 0 || attemptNumber <= 0) {
			throw new IllegalArgumentException("근로배정 ID와 시도 번호는 양수여야 합니다.");
		}

		Objects.requireNonNull(status, "정리 결과 상태가 필요합니다.");

		if (status == Status.PAID) {
			if (payment == null || nextAttemptNumber != null || payment.workAssignmentId() != workAssignmentId) {
				throw new IllegalArgumentException("지급 완료 응답에는 해당 근무의 성공 결과가 필요합니다.");
			}
		} else {
			if (payment != null || nextAttemptNumber == null || attemptNumber == Long.MAX_VALUE
				|| nextAttemptNumber.longValue() != attemptNumber + 1L) {
				throw new IllegalArgumentException("재시도 허용 응답에는 바로 다음 시도 번호가 필요합니다.");
			}
		}
	}

	public static SalaryPaymentResolutionResponse paid(SalaryPaymentRequest request, SalaryPaymentResponse payment) {
		return new SalaryPaymentResolutionResponse(request.workAssignmentId(), request.attemptNumber(), Status.PAID,
			null, payment);
	}

	public static SalaryPaymentResolutionResponse retryAllowed(SalaryPaymentRequest request, long nextAttemptNumber) {
		return new SalaryPaymentResolutionResponse(request.workAssignmentId(), request.attemptNumber(),
			Status.RETRY_ALLOWED, nextAttemptNumber, null);
	}

	@Override
	public String toString() {
		return "SalaryPaymentResolutionResponse[REDACTED]";
	}
}