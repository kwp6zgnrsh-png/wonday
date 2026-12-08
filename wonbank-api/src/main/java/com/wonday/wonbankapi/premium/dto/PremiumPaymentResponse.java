package com.wonday.wonbankapi.premium.dto;

import java.time.OffsetDateTime;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.wonday.wonbankapi.premium.dto.deserializer.PremiumHoneyAmountDeserializer;

public record PremiumPaymentResponse(
	long contractId,
	long installmentNumber,
	String transactionRef,
	String sourceAccountRef,
	String insurerAccountRef,
	long amount,
	String currency,
	OffsetDateTime completedAt,
	@JsonInclude(JsonInclude.Include.NON_DEFAULT)
	@JsonDeserialize(using = PremiumHoneyAmountDeserializer.class) long honeyAmount
) {
	public PremiumPaymentResponse(long contractId, long installmentNumber, String transactionRef,
		String sourceAccountRef, String insurerAccountRef, long amount, String currency, OffsetDateTime completedAt) {
		this(contractId, installmentNumber, transactionRef, sourceAccountRef, insurerAccountRef, amount, currency, completedAt, 0L);
	}
}