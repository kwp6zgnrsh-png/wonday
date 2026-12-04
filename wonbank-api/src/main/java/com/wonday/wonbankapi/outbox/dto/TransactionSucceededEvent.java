package com.wonday.wonbankapi.outbox.dto;

import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

public record TransactionSucceededEvent(
	int schemaVersion,
	String eventRef,
	String eventType,
	OffsetDateTime occurredAt,
	ClientService clientService,
	String transactionRef,
	TransactionType transactionType,
	String businessReference,
	@Nullable String sourceAccountRef,
	String destinationAccountRef,
	long amount,
	String currency,
	Status status,
	OffsetDateTime completedAt
) {
}