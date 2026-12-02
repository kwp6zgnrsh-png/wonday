package com.wonday.wonbankapi.onewon.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record OneWonConfirmRequest(

	@NotBlank
	@Size(max = 100)
	@Pattern(regexp = "[\\x21-\\x7E]{1,100}")
	String externalMemberId,

	@NotBlank
	@Pattern(regexp = "[0-9]{6}")
	String code

) {

	@Override
	public String toString() {
		return "OneWonConfirmRequest[REDACTED]";
	}
}