package com.wonday.insurance.banking;

import java.util.UUID;

/* kwp6zgnrsh */
public record WonbankClaimPayoutRequest(long payoutId, String externalMemberId, String grantRef, long amount,
										long attemptNumber) {

	public WonbankClaimPayoutRequest {
		if (payoutId <= 0 || amount <= 0 || attemptNumber <= 0) {
			throw new IllegalArgumentException("유효한 보험금 지급 ID·금액·시도 번호가 필요합니다.");
		}

		if (externalMemberId == null) {
			throw new IllegalArgumentException("보험 회원 ID가 필요합니다.");
		}

		long memberId = Long.parseLong(externalMemberId);

		if (memberId <= 0 || !Long.toString(memberId).equals(externalMemberId)) {
			throw new IllegalArgumentException("보험 회원 ID가 올바르지 않습니다.");
		}

		grantRef = canonicalUuid(grantRef);
	}

	// 기존 호출은 첫 번째 지급 시도로 취급한다.
	public WonbankClaimPayoutRequest(long payoutId, String externalMemberId, String grantRef, long amount) {
		this(payoutId, externalMemberId, grantRef, amount, 1L);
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
		return "WonbankClaimPayoutRequest[REDACTED]";
	}
}