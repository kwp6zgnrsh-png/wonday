package com.wonday.wonbankapi.accountgrant.dto;

import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AccountGrantVerificationRequest(
	@NotBlank @Size(max = 19) @Pattern(regexp = "[1-9][0-9]*") String externalMemberId,

	@NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
		+ "-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String accountRef,

	@NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
		+ "-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String grantRef,

	@NotNull Scope scope) {

	@Override
	public String toString() {
		return "AccountGrantVerificationRequest[REDACTED]";
	}
}