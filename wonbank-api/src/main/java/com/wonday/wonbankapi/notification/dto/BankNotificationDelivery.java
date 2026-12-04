package com.wonday.wonbankapi.notification.dto;

public record BankNotificationDelivery(
	Long customerId,
	String notificationRef
) {
}