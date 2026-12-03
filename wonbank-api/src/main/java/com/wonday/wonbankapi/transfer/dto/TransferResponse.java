package com.wonday.wonbankapi.transfer.dto;

import java.time.OffsetDateTime;

public record TransferResponse(
	String transferRef,
	String transactionRef,
	String sourceAccountRef,
	String destinationBankCode,
	String destinationLastFour,
	long amount,
	String currency,
	OffsetDateTime completedAt
) {
}