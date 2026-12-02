package com.wonday.wonbankapi.customer.dto;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;

public record CustomerMeResponse(
	String customerRef,
	String loginId,
	String name,
	String phone,
	CustomerType customerType,
	NationalityType nationalityType,
	IdentityType identityType
) {

	public static CustomerMeResponse from(BankCustomer customer) {
		return new CustomerMeResponse(
			customer.getCustomerRef(),
			customer.getLoginId(),
			customer.getName(),
			customer.getPhone(),
			customer.getCustomerType(),
			customer.getNationalityType(),
			customer.getIdentityType()
		);
	}
}