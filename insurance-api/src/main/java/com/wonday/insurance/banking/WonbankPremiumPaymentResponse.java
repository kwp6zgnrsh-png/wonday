package com.wonday.insurance.banking;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/* kwp6zgnrsh */
public record WonbankPremiumPaymentResponse(long contractId, long installmentNumber, String transactionRef,
											String sourceAccountRef, String insurerAccountRef, long amount,
											String currency, OffsetDateTime completedAt, long honeyAmount) {

	public WonbankPremiumPaymentResponse(long contractId, long installmentNumber, String transactionRef, String sourceAccountRef, String insurerAccountRef, long amount, String currency, OffsetDateTime completedAt) {
		this(contractId, installmentNumber, transactionRef, sourceAccountRef, insurerAccountRef, amount, currency, completedAt, 0L);
	}

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	public WonbankPremiumPaymentResponse {
		if (honeyAmount < 0 || honeyAmount > amount) {
			throw new IllegalArgumentException("수납 꿀머니 금액이 올바르지 않습니다.");
		}
		if (contractId <= 0 || installmentNumber < 1 || installmentNumber > 12 || amount <= 0 || !"KRW".equals(
			currency)) {
			throw new IllegalArgumentException("원뱅킹 수납 결과의 계약·회차·금액·통화가 올바르지 않습니다.");
		}

		transactionRef = WonbankPremiumPaymentRequest.canonicalUuid(transactionRef);

		sourceAccountRef = WonbankPremiumPaymentRequest.canonicalUuid(sourceAccountRef);

		insurerAccountRef = WonbankPremiumPaymentRequest.canonicalUuid(insurerAccountRef);

		if (completedAt == null) {
			throw new IllegalArgumentException("수납 완료 시각이 필요합니다.");
		}

		LocalDateTime completedAtUtc = completedAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		if (completedAtUtc.isBefore(MYSQL_MIN) || completedAtUtc.isAfter(MYSQL_MAX)
			|| completedAtUtc.getNano() % 1_000 != 0) {
			throw new IllegalArgumentException("수납 완료 시각을 저장할 수 없습니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankPremiumPaymentResponse[REDACTED]";
	}
}