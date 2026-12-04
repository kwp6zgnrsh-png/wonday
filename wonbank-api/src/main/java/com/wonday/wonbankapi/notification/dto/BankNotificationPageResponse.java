package com.wonday.wonbankapi.notification.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

public record BankNotificationPageResponse(
	List<BankNotificationResponse> notifications,
	@Nullable Long nextCursor,
	boolean hasNext
) {

	public BankNotificationPageResponse {
		notifications = List.copyOf(notifications);
	}
}