package com.wonday.insurance.banklink;

import java.util.UUID;

/* kwp6zgnrsh */
public record WonbankPayoutReceiveAccount(long memberId, String accountRef, String grantRef) {

	public WonbankPayoutReceiveAccount {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 보험 회원 ID가 필요합니다.");
		}

		accountRef = normalizeUuid(accountRef);
		grantRef = normalizeUuid(grantRef);
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("수령 계좌와 동의 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("수령 계좌와 동의 참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "WonbankPayoutReceiveAccount[REDACTED]";
	}
}