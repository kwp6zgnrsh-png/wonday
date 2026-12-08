package com.wonday.insurance.premium;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/* kwp6zgnrsh */
record PremiumPaymentReceipt(long contractId, long installmentNumber, String transactionRef, String sourceAccountRef,
							 String insurerAccountRef, long amount, String currency, LocalDateTime completedAtUtc, long honeyAmount) {

	PremiumPaymentReceipt(long contractId, long installmentNumber, String transactionRef, String sourceAccountRef, String insurerAccountRef, long amount, String currency, LocalDateTime completedAtUtc) {
		this(contractId, installmentNumber, transactionRef, sourceAccountRef, insurerAccountRef, amount, currency, completedAtUtc, 0L);
	}

	PremiumPaymentReceipt {
		if (honeyAmount < 0 || honeyAmount > amount) {
			throw new IllegalArgumentException("수납 꿀머니 금액이 올바르지 않습니다.");
		}
		if (contractId <= 0 || installmentNumber < 1 || installmentNumber > 12 || amount <= 0 || !"KRW".equals(
			currency)) {
			throw new IllegalArgumentException("올바른 보험료 수납 완료 정보가 필요합니다.");
		}

		transactionRef = normalizeUuid(transactionRef);
		sourceAccountRef = normalizeUuid(sourceAccountRef);
		insurerAccountRef = normalizeUuid(insurerAccountRef);

		completedAtUtc = Objects.requireNonNull(completedAtUtc, "수납 완료 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("거래와 계좌 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("올바른 UUID 참조값이 필요합니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "PremiumPaymentReceipt[REDACTED]";
	}
}