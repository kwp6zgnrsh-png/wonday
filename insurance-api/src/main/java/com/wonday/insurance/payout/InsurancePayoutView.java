package com.wonday.insurance.payout;

import java.time.OffsetDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.api.ApiTime;

/* kwp6zgnrsh */
record InsurancePayoutView(
	long payoutId,
	long claimCaseId,
	long amount,
	String currency,
	String status,
	@Nullable String transactionRef,
	@Nullable OffsetDateTime requestedAt,
	@Nullable OffsetDateTime paidAt
) {

	static InsurancePayoutView from(InsurancePayout payout) {
		return new InsurancePayoutView(
			Objects.requireNonNull(payout.getId()),
			payout.getClaimCaseId(),
			payout.getAmount(),
			payout.getCurrency(),
			payout.getStatus().name(),
			payout.getTransactionRef(),
			ApiTime.fromUtc(payout.getRequestedAt()),
			ApiTime.fromUtc(payout.getPaidAt())
		);
	}

	@Override
	public String toString() {
		return "InsurancePayoutView[REDACTED]";
	}
}