package com.wonday.insurance.banking;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "wonbank_callback_inbox")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WonbankCallbackInbox {

	/* kwp6zgnrsh */
	enum Status {
		PENDING, PROCESSED
	}

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "event_ref", nullable = false, length = 36, updatable = false)
	private String eventRef;

	@Column(name = "transaction_ref", nullable = false, length = 36, updatable = false)
	private String transactionRef;

	@Column(name = "transaction_type", nullable = false, length = 32, updatable = false)
	private String transactionType;

	@Column(name = "business_reference", nullable = false, length = 100, updatable = false)
	private String businessReference;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, columnDefinition = "JSON", updatable = false)
	private String payload;

	@Column(name = "payload_sha256", nullable = false, length = 64, updatable = false)
	private String payloadSha256;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Status status;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "received_at", nullable = false, updatable = false)
	private LocalDateTime receivedAt;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "processed_at")
	private LocalDateTime processedAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "next_attempt_at", nullable = false)
	private LocalDateTime nextAttemptAt;

	@Column(name = "attempt_count", nullable = false)
	private long attemptCount;

	@Nullable
	@Column(name = "last_error_code", length = 64)
	private String lastErrorCode;

	@Version
	@Column(nullable = false)
	private long version;

	static WonbankCallbackInbox received(String eventRef, String transactionRef, String transactionType,
		String businessReference, String payload, String payloadSha256, LocalDateTime nowUtc) {
		String normalizedEventRef = normalizeUuid(eventRef);
		String normalizedTransactionRef = normalizeUuid(transactionRef);

		if (!"PREMIUM".equals(transactionType) && !"CLAIM_PAYOUT".equals(transactionType)
			&& !"ONE_WON_VERIFICATION".equals(transactionType)) {

			throw new IllegalArgumentException("지원하지 않는 보험 거래 종류입니다.");
		}

		if (businessReference == null || !businessReference.matches("[\\x21-\\x7E]{1,100}")) {

			throw new IllegalArgumentException("올바른 거래 업무 참조값이 필요합니다.");
		}

		if (payload == null || payload.isBlank()) {
			throw new IllegalArgumentException("검증된 콜백 본문이 필요합니다.");
		}

		if (payloadSha256 == null || !payloadSha256.matches("[0-9a-f]{64}")) {

			throw new IllegalArgumentException("콜백 내용의 SHA-256 지문이 필요합니다.");
		}

		LocalDateTime now = normalizeTime(nowUtc);

		WonbankCallbackInbox inbox = new WonbankCallbackInbox();

		inbox.eventRef = normalizedEventRef;
		inbox.transactionRef = normalizedTransactionRef;
		inbox.transactionType = transactionType;
		inbox.businessReference = businessReference;
		inbox.payload = payload;
		inbox.payloadSha256 = payloadSha256;
		inbox.status = Status.PENDING;
		inbox.receivedAt = now;
		inbox.nextAttemptAt = now;

		return inbox;
	}

	void markProcessed(LocalDateTime nowUtc) {
		if (status == Status.PROCESSED) {
			return;
		}

		LocalDateTime now = normalizeTime(nowUtc);

		status = Status.PROCESSED;
		processedAt = now.isBefore(receivedAt) ? receivedAt : now;
		lastErrorCode = null;
	}

	void defer(String errorCode, LocalDateTime nextAttemptAtUtc, LocalDateTime nowUtc) {
		if (status != Status.PENDING) {
			throw new IllegalStateException("미처리 콜백만 재예약할 수 있습니다.");
		}

		if (errorCode == null || !errorCode.matches("[A-Z0-9_]{1,64}")) {
			throw new IllegalArgumentException("올바른 콜백 재처리 사유 코드가 필요합니다.");
		}

		LocalDateTime now = normalizeTime(nowUtc);
		LocalDateTime next = normalizeTime(nextAttemptAtUtc);

		if (!next.isAfter(now)) {
			throw new IllegalArgumentException("다음 처리 시각은 현재보다 늦어야 합니다.");
		}

		long nextCount = Math.incrementExact(attemptCount);

		attemptCount = nextCount;
		nextAttemptAt = next;
		lastErrorCode = errorCode;
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("이벤트와 거래 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	private static LocalDateTime normalizeTime(LocalDateTime value) {
		LocalDateTime normalized = Objects.requireNonNull(value, "시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		if (normalized.isBefore(MYSQL_MIN) || normalized.isAfter(MYSQL_MAX)) {

			throw new IllegalArgumentException("시각이 DB 저장 범위를 벗어났습니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "WonbankCallbackInbox[REDACTED]";
	}
}