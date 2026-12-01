package com.wonday.wonbankapi.customer.dto;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;

public record SignupResponse(
	String customerRef,
	String loginId,
	String name,
	NationalityType nationalityType
) {
	public static SignupResponse from(BankCustomer customer) {
		return new SignupResponse(
			customer.getCustomerRef(),
			customer.getLoginId(),
			customer.getName(),
			customer.getNationalityType()
		);
	}
}