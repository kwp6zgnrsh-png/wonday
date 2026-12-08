package com.wonday.insurance.banking;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/* kwp6zgnrsh */
public record WonbankPremiumTransactionResponse(String transactionRef, String transactionType, String businessReference,
												String sourceAccountRef, String destinationAccountRef, long amount,
												String currency, Status status, @Nullable String failureCode,
												OffsetDateTime requestedAt, @Nullable OffsetDateTime completedAt, long honeyAmount) {

	public WonbankPremiumTransactionResponse(String transactionRef, String transactionType, String businessReference, String sourceAccountRef, String destinationAccountRef, long amount, String currency, Status status, String failureCode, OffsetDateTime requestedAt, OffsetDateTime completedAt) {
		this(transactionRef, transactionType, businessReference, sourceAccountRef, destinationAccountRef, amount, currency, status, failureCode, requestedAt, completedAt, 0L);
	}

	public enum Status {
		REQUESTED, PROCESSING, SUCCEEDED, FAILED
	}

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	public WonbankPremiumTransactionResponse {
		if (honeyAmount < 0 || honeyAmount > amount) {
			throw new IllegalArgumentException("수납 꿀머니 금액이 올바르지 않습니다.");
		}
		transactionRef = WonbankPremiumPaymentRequest.canonicalUuid(transactionRef);

		sourceAccountRef = WonbankPremiumPaymentRequest.canonicalUuid(sourceAccountRef);

		destinationAccountRef = WonbankPremiumPaymentRequest.canonicalUuid(destinationAccountRef);

		if (!"PREMIUM".equals(transactionType) || businessReference == null || businessReference.isBlank()
			|| businessReference.length() > 100 || amount <= 0 || !"KRW".equals(currency)) {
			throw new IllegalArgumentException("보험료 거래 조회 응답이 올바르지 않습니다.");
		}

		Objects.requireNonNull(status, "거래 상태가 필요합니다.");

		requireStorableTime(requestedAt);

		if (completedAt != null) {
			requireStorableTime(completedAt);
		}

		if (status == Status.SUCCEEDED && (completedAt == null || failureCode != null)) {
			throw new IllegalArgumentException("성공 거래의 완료 정보가 올바르지 않습니다.");
		}

		if ((status == Status.REQUESTED || status == Status.PROCESSING) && completedAt != null) {
			throw new IllegalArgumentException("처리 중인 거래에는 완료 시각을 설정할 수 없습니다.");
		}

		if (failureCode != null && (status != Status.FAILED || !failureCode.matches("[A-Z0-9_]{1,64}"))) {
			throw new IllegalArgumentException("거래 실패 정보가 올바르지 않습니다.");
		}
	}

	private static void requireStorableTime(OffsetDateTime value) {
		if (value == null) {
			throw new IllegalArgumentException("거래 요청 시각이 필요합니다.");
		}

		LocalDateTime utc = value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		if (utc.isBefore(MYSQL_MIN) || utc.isAfter(MYSQL_MAX) || utc.getNano() % 1_000 != 0) {
			throw new IllegalArgumentException("거래 시각을 저장할 수 없습니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankPremiumTransactionResponse[REDACTED]";
	}
}