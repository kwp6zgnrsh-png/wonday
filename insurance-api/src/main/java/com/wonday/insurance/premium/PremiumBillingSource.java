package com.wonday.insurance.premium;

import java.time.LocalDateTime;

/* kwp6zgnrsh */
record PremiumBillingSource(
	long contractId,
	long memberId,
	long productVersionId,
	boolean termsAccepted,
	LocalDateTime acceptedAtUtc,
	String status,
	String premiumTerms
) {

	@Override
	public String toString() {
		return "PremiumBillingSource[REDACTED]";
	}
}