package com.wonday.wonbankapi.funding.dto;

import java.util.UUID;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;

import tools.jackson.databind.annotation.JsonDeserialize;

public record SimulationFundingRequest(String fundingRef, String accountRef,
									   @JsonDeserialize(using = StrictLongDeserializer.class) long amount) {

	public SimulationFundingRequest {
		fundingRef = normalizeUuid(fundingRef, "모의 자금 공급 참조값");

		accountRef = normalizeUuid(accountRef, "충전 대상 계좌 참조값");

		if (amount <= 0) {
			throw new IllegalArgumentException("공급 금액은 0보다 커야 합니다.");
		}
	}

	private static String normalizeUuid(String value, String fieldName) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(fieldName + "이 필요합니다.");
		}

		String canonical;

		try {
			canonical = UUID.fromString(value).toString();
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException(fieldName + "은 UUID 형식이어야 합니다.", exception);
		}

		if (!canonical.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException(fieldName + "은 UUID 형식이어야 합니다.");
		}

		return canonical;
	}
}