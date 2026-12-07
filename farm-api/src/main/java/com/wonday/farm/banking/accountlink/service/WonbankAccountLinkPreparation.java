package com.wonday.farm.banking.accountlink.service;

import org.jspecify.annotations.Nullable;

import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationRequest;
import com.wonday.farm.salary.validation.SalaryAccountValidator.NormalizedAccount;

/* kwp6zgnrsh */
record WonbankAccountLinkPreparation(
	long memberId,
	long memberVersion,
	long memberLinkId,
	long memberLinkVersion,
	long wonbankLinkId,
	@Nullable Long accountLinkVersion,
	NormalizedAccount account,
	WonbankAccountGrantVerificationRequest request
) {

	@Override
	public String toString() {
		return "WonbankAccountLinkPreparation[REDACTED]";
	}
}