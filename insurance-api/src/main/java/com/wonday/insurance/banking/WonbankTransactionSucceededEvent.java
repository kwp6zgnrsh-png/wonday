package com.wonday.insurance.banking;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import com.fasterxml.jackson.annotation.JsonInclude;

/* kwp6zgnrsh */
public record WonbankTransactionSucceededEvent(int schemaVersion, String eventRef, String eventType,
											   OffsetDateTime occurredAt, String clientService, String transactionRef,
											   String transactionType, String businessReference,
											   String sourceAccountRef, String destinationAccountRef, long amount,
											   String currency, String status, OffsetDateTime completedAt, @JsonInclude(JsonInclude.Include.NON_DEFAULT) long honeyAmount) {

	public WonbankTransactionSucceededEvent(int schemaVersion, String eventRef, String eventType,
		OffsetDateTime occurredAt, String clientService, String transactionRef, String transactionType,
		String businessReference, String sourceAccountRef, String destinationAccountRef, long amount,
		String currency, String status, OffsetDateTime completedAt) {
		this(schemaVersion, eventRef, eventType, occurredAt, clientService, transactionRef, transactionType,
			businessReference, sourceAccountRef, destinationAccountRef, amount, currency, status, completedAt, 0L);
	}

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	public WonbankTransactionSucceededEvent {
		boolean supportedSchema = (schemaVersion == 1 && honeyAmount == 0)
			|| (schemaVersion == 2 && "PREMIUM".equals(transactionType) && honeyAmount > 0 && honeyAmount <= amount);
		if (!supportedSchema || !"TRANSACTION_SUCCEEDED".equals(eventType) || !"INSURANCE".equals(clientService)
			|| !"SUCCEEDED".equals(status) || !"KRW".equals(currency) || amount <= 0) {

			throw new IllegalArgumentException("보험 서버의 성공 거래 이벤트가 아닙니다.");
		}

		eventRef = normalizeUuid(eventRef);
		transactionRef = normalizeUuid(transactionRef);
		sourceAccountRef = normalizeUuid(sourceAccountRef);
		destinationAccountRef = normalizeUuid(destinationAccountRef);

		occurredAt = normalizeTime(occurredAt);
		completedAt = normalizeTime(completedAt);

		if (!occurredAt.equals(completedAt)) {
			throw new IllegalArgumentException("성공 이벤트 시각과 거래 완료 시각이 일치하지 않습니다.");
		}

		if (transactionType == null || businessReference == null) {
			throw new IllegalArgumentException("거래 종류와 업무 참조값이 필요합니다.");
		}

		switch (transactionType) {
			case "CLAIM_PAYOUT" -> {
				if (!businessReference.startsWith("claim-payout:")) {
					throw invalidReference();
				}

				positiveDecimal(businessReference.substring("claim-payout:".length()));
			}

			case "PREMIUM" -> {
				String[] parts = businessReference.split(":", -1);

				if (parts.length != 3 || !"premium".equals(parts[0])) {
					throw invalidReference();
				}

				positiveDecimal(parts[1]);

				long installmentNumber = positiveDecimal(parts[2]);

				if (installmentNumber > 12) {
					throw invalidReference();
				}
			}

			case "ONE_WON_VERIFICATION" -> {
				businessReference = normalizeUuid(businessReference);

				if (amount != 1L) {
					throw new IllegalArgumentException("1원 인증 거래의 금액은 1원이어야 합니다.");
				}
			}

			default -> throw new IllegalArgumentException("지원하지 않는 보험 거래 종류입니다.");
		}
	}

	private static long positiveDecimal(String value) {
		if (!value.matches("[1-9][0-9]{0,18}")) {
			throw invalidReference();
		}

		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalidReference();
		}
	}

	private static IllegalArgumentException invalidReference() {
		return new IllegalArgumentException("거래 업무 참조값이 올바르지 않습니다.");
	}

	private static String normalizeUuid(String value) {
		return WonbankClaimPayoutRequest.canonicalUuid(value);
	}

	private static OffsetDateTime normalizeTime(OffsetDateTime value) {
		if (value == null) {
			throw new IllegalArgumentException("이벤트와 거래 완료 시각이 필요합니다.");
		}

		OffsetDateTime normalized = value.withOffsetSameInstant(ZoneOffset.UTC);

		LocalDateTime utc = normalized.toLocalDateTime();

		if (utc.isBefore(MYSQL_MIN) || utc.isAfter(MYSQL_MAX) || utc.getNano() % 1_000 != 0) {

			throw new IllegalArgumentException("이벤트 시각을 저장할 수 없습니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "WonbankTransactionSucceededEvent[REDACTED]";
	}
}