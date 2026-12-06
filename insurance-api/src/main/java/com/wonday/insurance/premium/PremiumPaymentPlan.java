package com.wonday.insurance.premium;

import com.wonday.insurance.banking.WonbankPremiumPaymentRequest;

/* kwp6zgnrsh */
sealed interface PremiumPaymentPlan {

	/* kwp6zgnrsh */
	record AlreadyPaid(PremiumBillView bill)
		implements PremiumPaymentPlan {
	}

	/* kwp6zgnrsh */
	record Waiting(PremiumBillView bill)
		implements PremiumPaymentPlan {
	}

	/* kwp6zgnrsh */
	record Execute(
		long memberId,
		long billId,
		String leaseToken,
		boolean recovery,
		WonbankPremiumPaymentRequest request,
		String sourceAccountRef
	) implements PremiumPaymentPlan {

		@Override
		public String toString() {
			return "PremiumPaymentPlan.Execute[REDACTED]";
		}
	}
}