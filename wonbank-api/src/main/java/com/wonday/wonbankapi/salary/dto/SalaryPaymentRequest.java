package com.wonday.wonbankapi.salary.dto;

import java.util.UUID;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;

import tools.jackson.databind.annotation.JsonDeserialize;

public record SalaryPaymentRequest(@JsonDeserialize(using = StrictLongDeserializer.class) long workAssignmentId,

								   String employerExternalMemberId, String workerExternalMemberId,
								   String employerGrantRef, String workerGrantRef,

								   @JsonDeserialize(using = StrictLongDeserializer.class) long amount) {

	public SalaryPaymentRequest {
		if (workAssignmentId <= 0) {
			throw new IllegalArgumentException("근로배정 ID는 양수여야 합니다.");
		}

		employerExternalMemberId = validateMemberId(employerExternalMemberId, "고용주");

		workerExternalMemberId = validateMemberId(workerExternalMemberId, "근로자");

		if (employerExternalMemberId.equals(workerExternalMemberId)) {
			throw new IllegalArgumentException("고용주와 근로자는 서로 다른 회원이어야 합니다.");
		}

		employerGrantRef = normalizeGrantRef(employerGrantRef, "고용주 출금 동의");

		workerGrantRef = normalizeGrantRef(workerGrantRef, "근로자 수령 동의");

		if (employerGrantRef.equals(workerGrantRef)) {
			throw new IllegalArgumentException("출금 동의와 수령 동의는 서로 달라야 합니다.");
		}

		if (amount <= 0) {
			throw new IllegalArgumentException("급여는 0보다 커야 합니다.");
		}
	}

	public String businessReference() {
		return "salary:" + workAssignmentId;
	}

	private static String validateMemberId(String value, String memberType) {
		if (value == null || !value.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException(memberType + " 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다.");
		}

		return value;
	}

	private static String normalizeGrantRef(String value, String fieldName) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(fieldName + " 참조값이 필요합니다.");
		}

		String canonical = UUID.fromString(value).toString();

		if (!canonical.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException(fieldName + " 참조값은 UUID 형식이어야 합니다.");
		}

		return canonical;
	}

	@Override
	public String toString() {
		return "SalaryPaymentRequest[REDACTED]";
	}
}