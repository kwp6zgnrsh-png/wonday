package com.wonday.insurance.banking;

import java.util.UUID;

/* kwp6zgnrsh */
public record WonbankPremiumPaymentRequest(long contractId, long installmentNumber, String externalMemberId,
										   String grantRef, long amount, long attemptNumber, long honeyAmount) {

	public WonbankPremiumPaymentRequest {
		if (contractId <= 0 || installmentNumber < 1 || installmentNumber > 12 || amount <= 0) {
			throw new IllegalArgumentException("유효한 계약·납부 회차·보험료가 필요합니다.");
		}

		if (honeyAmount < 0 || honeyAmount > amount) {
			throw new IllegalArgumentException("사용 꿀머니는 0 이상 보험료 이하여야 합니다.");
		}

		if (externalMemberId == null) {
			throw new IllegalArgumentException("보험 회원 ID가 필요합니다.");
		}

		long memberId = Long.parseLong(externalMemberId);

		if (memberId <= 0 || !Long.toString(memberId).equals(externalMemberId)) {
			throw new IllegalArgumentException("보험 회원 ID가 올바르지 않습니다.");
		}

		if (attemptNumber <= 0) {
			throw new IllegalArgumentException("출금 시도 번호는 양수여야 합니다.");
		}

		grantRef = canonicalUuid(grantRef);
	}

	// 기존 호출부와 테스트는 최초 시도인 1번을 사용한다.
	public WonbankPremiumPaymentRequest(long contractId, long installmentNumber, String externalMemberId,
		String grantRef, long amount) {
		this(contractId, installmentNumber, externalMemberId, grantRef, amount, 1L);
	}

	public WonbankPremiumPaymentRequest(long contractId, long installmentNumber, String externalMemberId,
		String grantRef, long amount, long attemptNumber) {
		this(contractId, installmentNumber, externalMemberId, grantRef, amount, attemptNumber, 0L);
	}

	public long cashAmount() {
		return amount - honeyAmount;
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
		return "WonbankPremiumPaymentRequest[REDACTED]";
	}
}