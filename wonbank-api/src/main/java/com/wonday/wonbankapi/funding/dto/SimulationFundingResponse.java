package com.wonday.wonbankapi.funding.dto;

import java.time.OffsetDateTime;

public record SimulationFundingResponse(
	String fundingRef,
	String transactionRef,
	String accountRef,
	long amount,
	String currency,
	OffsetDateTime completedAt
) {
}