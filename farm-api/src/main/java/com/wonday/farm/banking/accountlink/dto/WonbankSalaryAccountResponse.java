package com.wonday.farm.banking.accountlink.dto;

import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;

/* kwp6zgnrsh */
public record WonbankSalaryAccountResponse(boolean configured, boolean expired, Purpose purpose, long version,
										   @Nullable String accountRef, @Nullable String grantRef,
										   @Nullable String consentVersion, @Nullable OffsetDateTime expiresAt,
										   @Nullable OffsetDateTime verifiedAt) {

	public static WonbankSalaryAccountResponse none(Purpose purpose, long version) {
		return new WonbankSalaryAccountResponse(false, false, purpose, version, null, null, null, null, null);
	}

	@Override
	public String toString() {
		return "WonbankSalaryAccountResponse[REDACTED]";
	}
}