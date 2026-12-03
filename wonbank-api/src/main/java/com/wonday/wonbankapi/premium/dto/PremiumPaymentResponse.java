package com.wonday.wonbankapi.premium.dto;

import java.time.OffsetDateTime;

public record PremiumPaymentResponse(
	long contractId,
	long installmentNumber,
	String transactionRef,
	String sourceAccountRef,
	String insurerAccountRef,
	long amount,
	String currency,
	OffsetDateTime completedAt
) {
}