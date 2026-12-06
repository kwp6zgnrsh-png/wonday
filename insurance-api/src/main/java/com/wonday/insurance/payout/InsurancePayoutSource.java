package com.wonday.insurance.payout;

/* kwp6zgnrsh */
public record InsurancePayoutSource(
	long memberId,
	String claimStatus,
	long assessmentId,
	long amount
) {

	@Override
	public String toString() {
		return "InsurancePayoutSource[REDACTED]";
	}
}