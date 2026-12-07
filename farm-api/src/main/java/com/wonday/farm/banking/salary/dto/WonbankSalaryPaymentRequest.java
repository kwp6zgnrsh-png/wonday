package com.wonday.farm.banking.salary.dto;

import java.util.UUID;

/* kwp6zgnrsh */
public record WonbankSalaryPaymentRequest(long workAssignmentId, String employerExternalMemberId,
										  String workerExternalMemberId, String employerGrantRef, String workerGrantRef,
										  long amount, long attemptNumber) {

	public WonbankSalaryPaymentRequest {
		if (workAssignmentId <= 0 || amount <= 0 || attemptNumber <= 0) {
			throw new IllegalArgumentException("근로배정 ID·금액·시도 번호는 양수여야 합니다.");
		}

		validateMemberId(employerExternalMemberId);
		validateMemberId(workerExternalMemberId);

		if (employerExternalMemberId.equals(workerExternalMemberId)) {
			throw new IllegalArgumentException("고용주와 근로자는 서로 다른 회원이어야 합니다.");
		}

		employerGrantRef = normalizeUuid(employerGrantRef);
		workerGrantRef = normalizeUuid(workerGrantRef);

		if (employerGrantRef.equals(workerGrantRef)) {
			throw new IllegalArgumentException("출금 동의와 수령 동의는 서로 달라야 합니다.");
		}
	}

	public WonbankSalaryPaymentRequest(long workAssignmentId, String employerExternalMemberId,
		String workerExternalMemberId, String employerGrantRef, String workerGrantRef, long amount) {
		this(workAssignmentId, employerExternalMemberId, workerExternalMemberId, employerGrantRef, workerGrantRef,
			amount, 1L);
	}

	private static void validateMemberId(String value) {
		if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
			throw new IllegalArgumentException("농업 회원 ID를 확인해 주세요.");
		}

		try {
			Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw new IllegalArgumentException("농업 회원 ID의 범위를 확인해 주세요.");
		}
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("동의 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("동의 참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "WonbankSalaryPaymentRequest[REDACTED]";
	}
}