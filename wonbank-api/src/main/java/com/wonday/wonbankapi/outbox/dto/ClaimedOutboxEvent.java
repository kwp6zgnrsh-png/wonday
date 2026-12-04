package com.wonday.wonbankapi.outbox.dto;

import java.time.LocalDateTime;
import java.util.Objects;

import com.wonday.wonbankapi.outbox.entity.OutboxEvent;

public record ClaimedOutboxEvent(Long eventId, String eventRef, Long transactionId, String eventType, String payload,
								 String lockToken, int attemptCount, LocalDateTime occurredAt,
								 LocalDateTime lockedUntil) {

	public static ClaimedOutboxEvent from(OutboxEvent event) {
		Objects.requireNonNull(event, "선점한 이벤트가 필요합니다.");

		if (event.getStatus() != OutboxEvent.Status.PROCESSING) {
			throw new IllegalStateException("처리 중인 이벤트만 선점 결과로 반환할 수 있습니다.");
		}

		return new ClaimedOutboxEvent(Objects.requireNonNull(event.getId()), event.getEventRef(),
			event.getTransactionId(), event.getEventType(), event.getPayload(),
			Objects.requireNonNull(event.getLockToken()), event.getAttemptCount(),
			Objects.requireNonNull(event.getOccurredAt()), Objects.requireNonNull(event.getLockedUntil()));
	}

	@Override
	public String toString() {
		return "ClaimedOutboxEvent[eventId=" + eventId + ", eventRef=" + eventRef + ", attemptCount=" + attemptCount
			+ "]";
	}
}