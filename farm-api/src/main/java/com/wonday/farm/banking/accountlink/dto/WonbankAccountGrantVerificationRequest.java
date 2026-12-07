package com.wonday.farm.banking.accountlink.dto;

import java.util.Objects;
import java.util.UUID;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;

/* kwp6zgnrsh */
public record WonbankAccountGrantVerificationRequest(String externalMemberId, String accountRef, String grantRef,
													 Purpose scope) {

	public WonbankAccountGrantVerificationRequest {
		if (externalMemberId == null) {
			throw new IllegalArgumentException("농업 회원 ID가 필요합니다.");
		}

		long memberId = Long.parseLong(externalMemberId);

		if (memberId <= 0 || !Long.toString(memberId).equals(externalMemberId)) {

			throw new IllegalArgumentException("농업 회원 ID가 올바르지 않습니다.");
		}

		accountRef = canonicalUuid(accountRef);
		grantRef = canonicalUuid(grantRef);

		Objects.requireNonNull(scope, "급여 계좌 목적이 필요합니다.");
	}

	static String canonicalUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("원뱅킹 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("원뱅킹 참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "WonbankAccountGrantVerificationRequest[REDACTED]";
	}
}