package com.wonday.wonbankapi.transaction.dto;

import java.time.OffsetDateTime;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.wonday.wonbankapi.premium.dto.deserializer.PremiumHoneyAmountDeserializer;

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
	OffsetDateTime completedAt,
	@JsonInclude(JsonInclude.Include.NON_DEFAULT)
	@JsonDeserialize(using = PremiumHoneyAmountDeserializer.class) long honeyAmount
) {
	public InternalTransactionResponse(String transactionRef, TransactionType transactionType, String businessReference,
		String sourceAccountRef, String destinationAccountRef, long amount, String currency, Status status,
		String failureCode, OffsetDateTime requestedAt, OffsetDateTime completedAt) {
		this(transactionRef, transactionType, businessReference, sourceAccountRef, destinationAccountRef,
			amount, currency, status, failureCode, requestedAt, completedAt, 0L);
	}
}