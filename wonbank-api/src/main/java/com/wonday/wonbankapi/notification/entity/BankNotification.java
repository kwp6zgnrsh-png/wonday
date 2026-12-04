package com.wonday.wonbankapi.notification.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.transaction.entity.BankEntry;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "bank_notification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BankNotification {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "notification_ref", nullable = false, updatable = false, length = 36, columnDefinition = "char(36)")
	private String notificationRef;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private Long customerId;

	@Column(name = "account_id", nullable = false, updatable = false)
	private Long accountId;

	@Column(name = "transaction_id", nullable = false, updatable = false)
	private Long transactionId;

	@Column(name = "entry_id", nullable = false, updatable = false)
	private Long entryId;

	@Column(name = "outbox_event_id", nullable = false, updatable = false)
	private Long outboxEventId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@Nullable
	@Column(name = "read_at")
	private LocalDateTime readAt;

	public static BankNotification create(OutboxEvent event, BankEntry entry, BankAccount account,
		LocalDateTime createdAt) {
		Objects.requireNonNull(event, "알림의 outbox 이벤트가 필요합니다.");
		Objects.requireNonNull(entry, "알림의 원장이 필요합니다.");
		Objects.requireNonNull(account, "알림의 계좌가 필요합니다.");

		requireSavedId(event.getId(), "outbox 이벤트");
		requireSavedId(entry.getId(), "원장");
		requireSavedId(account.getId(), "계좌");
		requireSavedId(account.getCustomerId(), "계좌 소유자");
		requireSavedId(event.getTransactionId(), "거래");

		if (!OutboxEvent.TRANSACTION_SUCCEEDED.equals(event.getEventType())) {
			throw new IllegalArgumentException("거래 완료 이벤트만 입출금 알림을 생성할 수 있습니다.");
		}

		if (!Objects.equals(event.getTransactionId(), entry.getTransactionId())) {
			throw new IllegalArgumentException("이벤트와 원장의 거래가 일치해야 합니다.");
		}

		if (!Objects.equals(entry.getAccountId(), account.getId())) {
			throw new IllegalArgumentException("원장과 알림 계좌가 일치해야 합니다.");
		}

		LocalDateTime normalizedTime = normalizeTime(createdAt);

		LocalDateTime occurredAt = Objects.requireNonNull(event.getOccurredAt(), "이벤트 발생 시각이 필요합니다.");

		LocalDateTime recordedAt = Objects.requireNonNull(entry.getRecordedAt(), "원장 기록 시각이 필요합니다.");

		if (normalizedTime.isBefore(occurredAt) || normalizedTime.isBefore(recordedAt)) {
			throw new IllegalArgumentException("알림 생성 시각은 이벤트·원장 기록 시각보다 빠를 수 없습니다.");
		}

		BankNotification notification = new BankNotification();

		notification.notificationRef = UUID.randomUUID().toString();
		notification.customerId = account.getCustomerId();
		notification.accountId = account.getId();
		notification.transactionId = event.getTransactionId();
		notification.entryId = entry.getId();
		notification.outboxEventId = event.getId();
		notification.createdAt = normalizedTime;

		return notification;
	}

	public void markRead(LocalDateTime readAt) {
		// 재요청하더라도 최초 읽음 시각을 유지한다.
		if (this.readAt != null) {
			return;
		}

		LocalDateTime normalizedTime = normalizeTime(readAt);

		if (normalizedTime.isBefore(createdAt)) {
			throw new IllegalArgumentException("읽음 시각은 알림 생성 시각보다 빠를 수 없습니다.");
		}

		this.readAt = normalizedTime;
	}

	private static void requireSavedId(@Nullable Long id, String target) {
		if (id == null || id <= 0) {
			throw new IllegalArgumentException("DB에 저장된 " + target + " 정보가 필요합니다.");
		}
	}

	private static LocalDateTime normalizeTime(LocalDateTime value) {
		// 호출부에서 UTC 시각을 전달한다.
		return Objects.requireNonNull(value, "시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);
	}
}