package com.wonday.wonbankapi.onewon.dto;

import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record OneWonStartRequest(

	@NotBlank @Size(max = 100) @Pattern(regexp = "[\\x21-\\x7E]{1,100}") String externalMemberId,

	@NotBlank @Size(max = 100) String name,

	@NotNull NationalityType nationalityType,

	@NotBlank @Pattern(regexp = "[0-9]{10,11}") String phone,

	@NotBlank @Pattern(regexp = "[0-9]{6}-?[0-9]{7}") String identityNumber,

	@NotBlank @Pattern(regexp = "[0-9]{3}") String bankCode,

	@NotBlank @Pattern(regexp = "(?:[0-9]{13}|[0-9]{4}-[0-9]{3}-[0-9]{6})") String accountNumber

) {

	@Override
	public String toString() {
		return "OneWonStartRequest[REDACTED]";
	}
}