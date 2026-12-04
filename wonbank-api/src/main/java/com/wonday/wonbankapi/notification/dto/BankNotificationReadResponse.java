package com.wonday.wonbankapi.notification.dto;

import java.time.OffsetDateTime;

public record BankNotificationReadResponse(
	String notificationRef,
	OffsetDateTime readAt
) {
}