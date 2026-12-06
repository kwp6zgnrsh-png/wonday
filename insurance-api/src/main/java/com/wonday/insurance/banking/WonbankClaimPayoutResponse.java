package com.wonday.insurance.banking;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/* kwp6zgnrsh */
public record WonbankClaimPayoutResponse(long payoutId, String transactionRef, String insurerAccountRef,
										 String destinationAccountRef, long amount, String currency,
										 OffsetDateTime completedAt) {

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	public WonbankClaimPayoutResponse {
		if (payoutId <= 0 || amount <= 0 || !"KRW".equals(currency)) {
			throw new IllegalArgumentException("원뱅킹 지급 결과의 지급 ID·금액·통화가 올바르지 않습니다.");
		}

		transactionRef = WonbankClaimPayoutRequest.canonicalUuid(transactionRef);

		insurerAccountRef = WonbankClaimPayoutRequest.canonicalUuid(insurerAccountRef);

		destinationAccountRef = WonbankClaimPayoutRequest.canonicalUuid(destinationAccountRef);

		if (completedAt == null) {
			throw new IllegalArgumentException("지급 완료 시각이 필요합니다.");
		}

		LocalDateTime completedAtUtc = completedAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		if (completedAtUtc.isBefore(MYSQL_MIN) || completedAtUtc.isAfter(MYSQL_MAX)
			|| completedAtUtc.getNano() % 1_000 != 0) {

			throw new IllegalArgumentException("지급 완료 시각을 저장할 수 없습니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankClaimPayoutResponse[REDACTED]";
	}
}