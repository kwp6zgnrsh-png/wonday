package com.wonday.wonbankapi.notification.dto;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.jspecify.annotations.Nullable;

import com.wonday.wonbankapi.notification.repository.BankNotificationRepository.NotificationRow;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

public record BankNotificationResponse(String notificationRef, String accountRef, String transactionRef,
									   TransactionType transactionType, long amountSigned, String currency,
									   OffsetDateTime recordedAt, OffsetDateTime createdAt,
									   @Nullable OffsetDateTime readAt) {

	public static BankNotificationResponse from(NotificationRow row) {
		LocalDateTime readAt = row.getReadAt();

		return new BankNotificationResponse(row.getNotificationRef(), row.getAccountRef(), row.getTransactionRef(),
			row.getTransactionType(), row.getAmountSigned(), row.getCurrency(), toKorea(row.getRecordedAt()),
			toKorea(row.getCreatedAt()), readAt == null ? null : toKorea(readAt));
	}

	private static OffsetDateTime toKorea(LocalDateTime utc) {
		return utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9));
	}
}