package com.wonday.wonbankapi.onewon.dto;

public record OneWonConfirmError(
	String code,
	String message,
	int remainingAttempts
) {
}