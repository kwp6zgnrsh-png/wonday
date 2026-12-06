package com.wonday.insurance.payout;

/* kwp6zgnrsh */
public record InsurancePayoutExecutionResult(
	long payoutId,
	Status status
) {

	/* kwp6zgnrsh */
	public enum Status {
		PAID, CONFIRMING
	}
}