package com.wonday.insurance.payout;

import com.wonday.insurance.banking.WonbankClaimPayoutRequest;

/* kwp6zgnrsh */
sealed interface InsurancePayoutPlan {

	/* kwp6zgnrsh */
	record AlreadyPaid(long payoutId) implements InsurancePayoutPlan {
	}

	/* kwp6zgnrsh */
	record Waiting(long payoutId) implements InsurancePayoutPlan {
	}

	/* kwp6zgnrsh */
	record Execute(long claimCaseId, long payoutId, String leaseToken, boolean recovery,
				   WonbankClaimPayoutRequest request, String destinationAccountRef) implements InsurancePayoutPlan {

		@Override
		public String toString() {
			return "InsurancePayoutPlan.Execute[REDACTED]";
		}
	}
}