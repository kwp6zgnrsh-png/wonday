package com.wonday.wonbankapi.onewon.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/* kwp6zgnrsh */
public record OneWonRecoveryRequest(
	@NotNull @Pattern(regexp = "[\\x21-\\x7E]{1,100}") String externalMemberId
) {
	@Override
	public String toString() { return "OneWonRecoveryRequest[REDACTED]"; }
}
