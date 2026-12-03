package com.wonday.wonbankapi.salary.dto;

import java.time.OffsetDateTime;

public record SalaryPaymentResponse(
	long workAssignmentId,
	String transactionRef,
	String employerAccountRef,
	String workerAccountRef,
	long amount,
	String currency,
	OffsetDateTime completedAt
) {
}