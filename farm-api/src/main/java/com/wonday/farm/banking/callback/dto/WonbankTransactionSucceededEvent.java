package com.wonday.farm.banking.callback.dto;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/* kwp6zgnrsh */
public record WonbankTransactionSucceededEvent(int schemaVersion, String eventRef, String eventType,
											   OffsetDateTime occurredAt, String clientService, String transactionRef,
											   String transactionType, String businessReference,
											   String sourceAccountRef, String destinationAccountRef, long amount,
											   String currency, String status, OffsetDateTime completedAt) {

	public WonbankTransactionSucceededEvent {
		if (schemaVersion != 1 || !"TRANSACTION_SUCCEEDED".equals(eventType) || !"FARM".equals(clientService)
			|| !"SUCCEEDED".equals(status) || !"KRW".equals(currency) || amount <= 0) {
			throw new IllegalArgumentException("농업 서버의 성공 거래 이벤트가 아닙니다.");
		}

		eventRef = normalizeUuid(eventRef);
		transactionRef = normalizeUuid(transactionRef);
		sourceAccountRef = normalizeUuid(sourceAccountRef);
		destinationAccountRef = normalizeUuid(destinationAccountRef);

		if (sourceAccountRef.equals(destinationAccountRef)) {
			throw new IllegalArgumentException("출금 계좌와 입금 계좌는 서로 달라야 합니다.");
		}

		occurredAt = normalizeTime(occurredAt);
		completedAt = normalizeTime(completedAt);

		if (!occurredAt.equals(completedAt)) {
			throw new IllegalArgumentException("이벤트 시각과 거래 완료 시각이 다릅니다.");
		}

		if (transactionType == null || businessReference == null) {
			throw new IllegalArgumentException("거래 종류와 업무 참조값이 필요합니다.");
		}

		switch (transactionType) {
			case "SALARY" -> {
				if (!businessReference.startsWith("salary:")) {
					throw invalidReference();
				}

				positiveDecimal(businessReference.substring("salary:".length()));
			}

			case "ONE_WON_VERIFICATION" -> {
				businessReference = normalizeUuid(businessReference);

				if (amount != 1L) {
					throw new IllegalArgumentException("1원 인증 거래 금액은 1원이어야 합니다.");
				}
			}

			default -> throw new IllegalArgumentException("지원하지 않는 농업 거래 종류입니다.");
		}
	}

	public long workAssignmentId() {
		if (!"SALARY".equals(transactionType)) {
			throw new IllegalStateException("급여 거래만 근로배정 ID를 가집니다.");
		}

		return positiveDecimal(businessReference.substring("salary:".length()));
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

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("이벤트·거래·계좌 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	private static OffsetDateTime normalizeTime(OffsetDateTime value) {
		if (value == null) {
			throw new IllegalArgumentException("이벤트와 거래 완료 시각이 필요합니다.");
		}

		OffsetDateTime normalized = value.withOffsetSameInstant(ZoneOffset.UTC);

		if (normalized.getYear() < 1000 || normalized.getYear() > 9999 || normalized.getNano() % 1000 != 0) {
			throw new IllegalArgumentException("이벤트 시각이 DB 저장 범위 또는 정밀도를 벗어났습니다.");
		}

		return normalized;
	}

	private static IllegalArgumentException invalidReference() {
		return new IllegalArgumentException("거래 업무 참조값이 올바르지 않습니다.");
	}

	@Override
	public String toString() {
		return "WonbankTransactionSucceededEvent[REDACTED]";
	}
}