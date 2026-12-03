package com.wonday.wonbankapi.funding.dto;

import java.util.UUID;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;

import tools.jackson.databind.annotation.JsonDeserialize;

public record SimulationFundingRequest(String fundingRef,

									   @JsonDeserialize(using = StrictLongDeserializer.class) long amount) {

	public SimulationFundingRequest {
		if (fundingRef == null || fundingRef.isBlank()) {
			throw new IllegalArgumentException("모의 자금 공급 참조값이 필요합니다.");
		}

		String canonicalRef = UUID.fromString(fundingRef).toString();

		if (!canonicalRef.equalsIgnoreCase(fundingRef)) {
			throw new IllegalArgumentException("모의 자금 공급 참조값은 UUID 형식이어야 합니다.");
		}

		fundingRef = canonicalRef;

		if (amount <= 0) {
			throw new IllegalArgumentException("공급 금액은 0보다 커야 합니다.");
		}
	}
}