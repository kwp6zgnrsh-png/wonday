package com.wonday.insurance.banklink;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/* kwp6zgnrsh */
public record WonbankAccountLinkRequest(
	@NotBlank
	@Pattern(
		regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
			+ "-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
	)
	String accountRef,

	@NotBlank
	@Pattern(
		regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
			+ "-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
	)
	String grantRef
) {

	@Override
	public String toString() {
		return "WonbankAccountLinkRequest[REDACTED]";
	}
}