package com.wonday.farm.banking.salary.dto;

import java.time.OffsetDateTime;

/* kwp6zgnrsh */
public record WonbankSalaryPaymentResult(long workAssignmentId, String transactionRef, String employerAccountRef,
										 String workerAccountRef, long amount, String currency,
										 OffsetDateTime completedAt) {

	@Override
	public String toString() {
		return "WonbankSalaryPaymentResult[REDACTED]";
	}
}