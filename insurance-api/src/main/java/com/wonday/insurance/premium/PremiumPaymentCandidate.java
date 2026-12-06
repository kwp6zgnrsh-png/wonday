package com.wonday.insurance.premium;

/* kwp6zgnrsh */
public record PremiumPaymentCandidate(
	long memberId,
	long contractId,
	int installmentNumber
) {
}