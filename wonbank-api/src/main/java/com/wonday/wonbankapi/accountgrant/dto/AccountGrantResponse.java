package com.wonday.wonbankapi.accountgrant.dto;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

public record AccountGrantResponse(
	String grantRef,
	Long linkId,
	String accountRef,
	ServiceCode serviceCode,
	Scope scope,
	String consentVersion,
	OffsetDateTime grantedAt,
	OffsetDateTime expiresAt,
	OffsetDateTime revokedAt
) {

	public static AccountGrantResponse from(
		AccountAccessGrant grant,
		String accountRef
	) {
		return new AccountGrantResponse(
			grant.getGrantRef(),
			grant.getLinkId(),
			accountRef,
			grant.getServiceCode(),
			grant.getScope(),
			grant.getConsentVersion(),
			toKst(grant.getGrantedAt()),
			toKst(grant.getExpiresAt()),
			toKst(grant.getRevokedAt())
		);
	}

	private static OffsetDateTime toKst(LocalDateTime utc) {
		return utc == null
			? null
			: utc.atOffset(ZoneOffset.UTC)
			.withOffsetSameInstant(ZoneOffset.ofHours(9));
	}
}