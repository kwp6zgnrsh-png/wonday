package com.wonday.wonbankapi.payout.dto;

import java.time.OffsetDateTime;

public record ClaimPayoutResponse(
	long payoutId,
	String transactionRef,
	String insurerAccountRef,
	String destinationAccountRef,
	long amount,
	String currency,
	OffsetDateTime completedAt
) {
}