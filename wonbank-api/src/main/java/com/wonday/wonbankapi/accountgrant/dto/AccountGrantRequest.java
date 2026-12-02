package com.wonday.wonbankapi.accountgrant.dto;

import java.time.OffsetDateTime;

import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record AccountGrantRequest(
	@NotNull
	@Positive
	Long linkId,

	@NotBlank
	@Pattern(
		regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
			+ "-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
	)
	String accountRef,

	@NotNull
	Scope scope,

	@NotBlank
	@Size(max = 64)
	String consentVersion,

	OffsetDateTime expiresAt
) {
}