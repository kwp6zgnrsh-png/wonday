package com.wonday.wonbankapi.salary.dto;

import java.util.UUID;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;
import com.wonday.wonbankapi.salary.dto.deserializer.SalaryPaymentAttemptNumberDeserializer;

import tools.jackson.databind.annotation.JsonDeserialize;

/* kwp6zgnrsh */
public record SalaryPaymentRequest(@JsonDeserialize(using = StrictLongDeserializer.class) long workAssignmentId,

								   String employerExternalMemberId, String workerExternalMemberId,
								   String employerGrantRef, String workerGrantRef,

								   @JsonDeserialize(using = StrictLongDeserializer.class) long amount,

								   @JsonDeserialize(using = SalaryPaymentAttemptNumberDeserializer.class) long attemptNumber) {

	public SalaryPaymentRequest {
		if (workAssignmentId <= 0 || amount <= 0 || attemptNumber <= 0) {
			throw new IllegalArgumentException("근로배정 ID·금액·시도 번호는 양수여야 합니다.");
		}

		validateMemberId(employerExternalMemberId);
		validateMemberId(workerExternalMemberId);

		if (employerExternalMemberId.equals(workerExternalMemberId)) {
			throw new IllegalArgumentException("고용주와 근로자는 서로 달라야 합니다.");
		}

		employerGrantRef = normalizeGrantRef(employerGrantRef);
		workerGrantRef = normalizeGrantRef(workerGrantRef);

		if (employerGrantRef.equals(workerGrantRef)) {
			throw new IllegalArgumentException("출금 동의와 수령 동의는 서로 달라야 합니다.");
		}
	}

	// 기존 Java 호출부는 최초 시도로 처리한다.
	public SalaryPaymentRequest(long workAssignmentId, String employerExternalMemberId, String workerExternalMemberId,
		String employerGrantRef, String workerGrantRef, long amount) {
		this(workAssignmentId, employerExternalMemberId, workerExternalMemberId, employerGrantRef, workerGrantRef,
			amount, 1L);
	}

	public String businessReference() {
		// 시도가 바뀌어도 같은 근무의 중복 지급은 허용하지 않는다.
		return "salary:" + workAssignmentId;
	}

	private static void validateMemberId(String value) {
		if (value == null || !value.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("외부 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다.");
		}
	}

	private static String normalizeGrantRef(String value) {
		if (value == null) {
			throw new IllegalArgumentException("급여 지급 동의 참조값이 필요합니다.");
		}

		String canonical = UUID.fromString(value).toString();

		if (!canonical.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("동의 참조값은 UUID 형식이어야 합니다.");
		}

		return canonical;
	}

	@Override
	public String toString() {
		return "SalaryPaymentRequest[REDACTED]";
	}
}