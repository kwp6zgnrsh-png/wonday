package com.wonday.wonbankapi.accountverification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AccountVerificationRequest(

	@NotBlank @Size(max = 100) @Pattern(regexp = "[\\x21-\\x7E]{1,100}") String externalMemberId,

	@NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
		+ "-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String grantRef,

	@NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
		+ "-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String accountRef

) {

	@Override
	public String toString() {
		return "AccountVerificationRequest[REDACTED]";
	}
}