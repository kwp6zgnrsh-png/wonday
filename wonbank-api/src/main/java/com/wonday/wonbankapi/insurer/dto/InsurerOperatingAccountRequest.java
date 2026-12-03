package com.wonday.wonbankapi.insurer.dto;

import java.util.UUID;

public record InsurerOperatingAccountRequest(String customerRef) {

	public InsurerOperatingAccountRequest {
		if (customerRef == null || customerRef.isBlank()) {
			throw new IllegalArgumentException("보험사 고객 참조값이 필요합니다.");
		}

		String canonicalRef = UUID.fromString(customerRef).toString();

		if (!canonicalRef.equalsIgnoreCase(customerRef)) {
			throw new IllegalArgumentException("고객 참조값은 UUID 형식이어야 합니다.");
		}

		customerRef = canonicalRef;
	}
}