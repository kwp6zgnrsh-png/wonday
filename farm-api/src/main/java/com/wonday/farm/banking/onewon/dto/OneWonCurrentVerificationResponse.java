package com.wonday.farm.banking.onewon.dto;

import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;

import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;

/* kwp6zgnrsh */
public record OneWonCurrentVerificationResponse(
	boolean exists,
	@Nullable String requestRef,
	@Nullable Status status,
	@Nullable String verificationRef,
	@Nullable OffsetDateTime requestedAt,
	@Nullable OffsetDateTime expiresAt
) {

	public static OneWonCurrentVerificationResponse none() {
		return new OneWonCurrentVerificationResponse(
			false, null, null, null, null, null
		);
	}

	@Override
	public String toString() {
		return "OneWonCurrentVerificationResponse[REDACTED]";
	}
}