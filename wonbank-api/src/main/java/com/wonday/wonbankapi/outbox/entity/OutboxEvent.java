package com.wonday.wonbankapi.outbox.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.wonday.wonbankapi.transaction.entity.BankTransaction;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "outbox_event")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEvent {

	public static final String TRANSACTION_SUCCEEDED = "TRANSACTION_SUCCEEDED";

	public enum Status {
		PENDING, PROCESSING, PUBLISHED, FAILED
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "event_ref", nullable = false, length = 36, columnDefinition = "char(36)")
	private String eventRef;

	@Column(name = "transaction_id", nullable = false)
	private Long transactionId;

	@Column(name = "event_type", nullable = false, length = 64)
	private String eventType;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, columnDefinition = "json")
	private String payload;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Status status;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Column(name = "next_attempt_at", nullable = false)
	private LocalDateTime nextAttemptAt;

	@Column(name = "lock_token", length = 36, columnDefinition = "char(36)")
	private String lockToken;

	@Column(name = "locked_until")
	private LocalDateTime lockedUntil;

	@Column(name = "last_error_code", length = 64)
	private String lastErrorCode;

	@Column(name = "occurred_at", nullable = false)
	private LocalDateTime occurredAt;

	@Column(name = "published_at")
	private LocalDateTime publishedAt;

	public static OutboxEvent pending(BankTransaction transaction, String eventRef, String payload) {
		Objects.requireNonNull(transaction, "이벤트를 생성할 거래가 필요합니다.");

		if (transaction.getId() == null || transaction.getId() <= 0) {
			throw new IllegalArgumentException("저장된 거래만 이벤트를 생성할 수 있습니다.");
		}

		if (transaction.getStatus() != BankTransaction.Status.SUCCEEDED) {
			throw new IllegalArgumentException("성공한 거래만 완료 이벤트를 생성할 수 있습니다.");
		}

		if (payload == null || payload.isBlank()) {
			throw new IllegalArgumentException("이벤트 본문이 필요합니다.");
		}

		String normalizedRef = normalizeEventRef(eventRef);

		LocalDateTime completedAt = Objects.requireNonNull(transaction.getCompletedAt(), "성공한 거래의 완료 시각이 필요합니다.")
			.truncatedTo(ChronoUnit.MICROS);

		OutboxEvent event = new OutboxEvent();

		event.eventRef = normalizedRef;
		event.transactionId = transaction.getId();
		event.eventType = TRANSACTION_SUCCEEDED;
		event.payload = payload;
		event.status = Status.PENDING;
		event.attemptCount = 0;
		event.nextAttemptAt = completedAt;
		event.occurredAt = completedAt;

		return event;
	}

	private static String normalizeEventRef(String value) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("이벤트 참조값이 필요합니다.");
		}

		String canonical;

		try {
			canonical = UUID.fromString(value).toString();
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("이벤트 참조값은 UUID 형식이어야 합니다.", exception);
		}

		if (!canonical.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("이벤트 참조값은 UUID 형식이어야 합니다.");
		}

		return canonical;
	}
}