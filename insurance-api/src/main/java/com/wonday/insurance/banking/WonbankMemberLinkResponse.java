package com.wonday.insurance.banking;

import java.util.UUID;

/* kwp6zgnrsh */
public record WonbankMemberLinkResponse(long linkId, String customerRef, String serviceCode, String externalMemberId) {

	public WonbankMemberLinkResponse {
		if (linkId <= 0) {
			throw new IllegalArgumentException("원뱅킹 회원 연결 ID가 올바르지 않습니다.");
		}

		if (customerRef == null) {
			throw new IllegalArgumentException("원뱅킹 고객 참조값이 필요합니다.");
		}

		String normalizedCustomerRef;

		try {
			normalizedCustomerRef = UUID.fromString(customerRef).toString();
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("원뱅킹 고객 참조값 형식이 올바르지 않습니다.");
		}

		if (!normalizedCustomerRef.equalsIgnoreCase(customerRef)) {
			throw new IllegalArgumentException("원뱅킹 고객 참조값 형식이 올바르지 않습니다.");
		}

		customerRef = normalizedCustomerRef;

		if (!"INSURANCE".equals(serviceCode)) {
			throw new IllegalArgumentException("보험 서비스의 회원 연결 응답이 아닙니다.");
		}

		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("응답의 보험 회원 식별값이 올바르지 않습니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankMemberLinkResponse[REDACTED]";
	}
}