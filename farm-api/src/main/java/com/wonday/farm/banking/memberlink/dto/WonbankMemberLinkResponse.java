package com.wonday.farm.banking.memberlink.dto;

import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;

/* kwp6zgnrsh */
public record WonbankMemberLinkResponse(
	boolean linked,
	@Nullable Long linkId,
	@Nullable String verifiedAccountRef,
	@Nullable OffsetDateTime linkedAt,
	@Nullable OffsetDateTime lastVerifiedAt
) {

	public static WonbankMemberLinkResponse none() {
		return new WonbankMemberLinkResponse(
			false, null, null, null, null
		);
	}

	@Override
	public String toString() {
		return "WonbankMemberLinkResponse[REDACTED]";
	}
}