package com.wonday.wonbankapi.memberlink.dto;

import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record MemberLinkRequest(
	@NotBlank
	@Pattern(regexp = "[\\x21-\\x7E]{1,100}")
	String externalMemberId,

	@NotBlank
	@Size(max = 100)
	String name,

	@NotNull
	NationalityType nationalityType,

	@NotBlank
	@Pattern(regexp = "[0-9]{10,11}")
	String phone,

	@NotBlank
	@Pattern(regexp = "[0-9]{6}-?[0-9]{7}")
	String identityNumber
) {

	@Override
	public String toString() {
		return "MemberLinkRequest[REDACTED]";
	}
}