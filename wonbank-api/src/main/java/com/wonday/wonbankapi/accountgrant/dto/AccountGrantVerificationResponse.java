package com.wonday.wonbankapi.accountgrant.dto;

import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;

import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;

public record AccountGrantVerificationResponse(
	Long linkId,
	String externalMemberId,
	String customerRef,
	String accountRef,
	String grantRef,
	Scope scope,
	String consentVersion,
	@Nullable OffsetDateTime expiresAt,
	OffsetDateTime checkedAt
) {

	@Override
	public String toString() {
		return "AccountGrantVerificationResponse[REDACTED]";
	}
}