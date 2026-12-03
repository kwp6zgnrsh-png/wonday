package com.wonday.wonbankapi.transaction.dto;

import java.time.OffsetDateTime;

import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

public record InternalTransactionResponse(
	String transactionRef,
	TransactionType transactionType,
	String businessReference,
	String sourceAccountRef,
	String destinationAccountRef,
	long amount,
	String currency,
	Status status,
	String failureCode,
	OffsetDateTime requestedAt,
	OffsetDateTime completedAt
) {
}