package com.wonday.wonbankapi.customer.dto;

import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SignupRequest(
	@NotBlank
	@Pattern(regexp = "[A-Za-z0-9._-]{4,12}")
	String loginId,

	@NotBlank
	@Size(min = 8, max = 72)
	String password,

	@NotBlank
	@Size(max = 100)
	String name,

	@NotBlank
	@Pattern(regexp = "[0-9]{10,11}")
	String phone,

	@NotNull
	NationalityType nationalityType,

	@NotBlank
	@Pattern(regexp = "[0-9]{6}-?[0-9]{7}")
	String identityNumber
) {

	@Override
	public String toString() {
		return "SignupRequest[REDACTED]";
	}
}