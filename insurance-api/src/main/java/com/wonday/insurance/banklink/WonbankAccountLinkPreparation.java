package com.wonday.insurance.banklink;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationRequest;

/* kwp6zgnrsh */
record WonbankAccountLinkPreparation(
	long memberId,
	long memberLinkId,
	long wonbankLinkId,
	String customerRef,
	WonbankAccountGrantVerificationRequest request,
	@Nullable Long expectedVersion
) {

	@Override
	public String toString() {
		return "WonbankAccountLinkPreparation[REDACTED]";
	}
}