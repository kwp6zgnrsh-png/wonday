package com.wonday.wonbankapi.premium.dto;

import java.util.UUID;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;

import tools.jackson.databind.annotation.JsonDeserialize;

public record PremiumPaymentRequest(@JsonDeserialize(using = StrictLongDeserializer.class) long contractId,

									@JsonDeserialize(using = StrictLongDeserializer.class) long installmentNumber,

									String externalMemberId, String grantRef,

									@JsonDeserialize(using = StrictLongDeserializer.class) long amount) {

	public PremiumPaymentRequest {
		if (contractId <= 0) {
			throw new IllegalArgumentException("보험 계약 ID는 양수여야 합니다.");
		}

		if (installmentNumber <= 0) {
			throw new IllegalArgumentException("납부 회차는 양수여야 합니다.");
		}

		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("외부 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다.");
		}

		if (grantRef == null || grantRef.isBlank()) {
			throw new IllegalArgumentException("보험료 출금 동의 참조값이 필요합니다.");
		}

		String canonicalGrantRef = UUID.fromString(grantRef).toString();

		if (!canonicalGrantRef.equalsIgnoreCase(grantRef)) {
			throw new IllegalArgumentException("동의 참조값은 UUID 형식이어야 합니다.");
		}

		grantRef = canonicalGrantRef;

		if (amount <= 0) {
			throw new IllegalArgumentException("보험료는 0보다 커야 합니다.");
		}
	}

	public String businessReference() {
		return "premium:" + contractId + ":" + installmentNumber;
	}

	@Override
	public String toString() {
		return "PremiumPaymentRequest[REDACTED]";
	}
}