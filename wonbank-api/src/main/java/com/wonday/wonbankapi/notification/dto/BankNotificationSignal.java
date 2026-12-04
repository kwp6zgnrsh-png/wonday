package com.wonday.wonbankapi.notification.dto;

import java.util.Objects;
import java.util.UUID;

public record BankNotificationSignal(String notificationRef) {

	public BankNotificationSignal {
		Objects.requireNonNull(notificationRef, "알림 참조값이 필요합니다.");

		String canonical = UUID.fromString(notificationRef).toString();

		if (!canonical.equalsIgnoreCase(notificationRef)) {
			throw new IllegalArgumentException("알림 참조값은 UUID 형식이어야 합니다.");
		}

		notificationRef = canonical;
	}
}