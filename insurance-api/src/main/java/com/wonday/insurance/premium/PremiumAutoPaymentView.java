package com.wonday.insurance.premium;

import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.api.ApiTime;

/* kwp6zgnrsh */
record PremiumAutoPaymentView(
	long contractId,
	boolean enabled,
	@Nullable OffsetDateTime enabledAt,
	@Nullable OffsetDateTime disabledAt
) {

	static PremiumAutoPaymentView from(PremiumAutoPayment setting) {
		return new PremiumAutoPaymentView(
			setting.getContractId(),
			setting.isEnabled(),
			ApiTime.fromUtc(setting.getEnabledAt()),
			ApiTime.fromUtc(setting.getDisabledAt())
		);
	}

	static PremiumAutoPaymentView notConfigured(long contractId) {
		return new PremiumAutoPaymentView(
			contractId,
			false,
			null,
			null
		);
	}
}