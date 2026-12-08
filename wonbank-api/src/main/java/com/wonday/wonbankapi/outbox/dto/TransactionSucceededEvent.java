package com.wonday.wonbankapi.outbox.dto;

import java.time.OffsetDateTime;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.wonday.wonbankapi.premium.dto.deserializer.PremiumHoneyAmountDeserializer;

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
	OffsetDateTime completedAt,
	@JsonInclude(JsonInclude.Include.NON_DEFAULT)
	@JsonDeserialize(using = PremiumHoneyAmountDeserializer.class) long honeyAmount
) {
	public TransactionSucceededEvent(int schemaVersion, String eventRef, String eventType, OffsetDateTime occurredAt,
		ClientService clientService, String transactionRef, TransactionType transactionType, String businessReference,
		String sourceAccountRef, String destinationAccountRef, long amount, String currency, Status status,
		OffsetDateTime completedAt) {
		this(schemaVersion, eventRef, eventType, occurredAt, clientService, transactionRef, transactionType,
			businessReference, sourceAccountRef, destinationAccountRef, amount, currency, status, completedAt, 0L);
	}
}