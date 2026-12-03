package com.wonday.wonbankapi.auth.security;

import java.io.Serial;
import java.util.List;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;

import lombok.Getter;

@Getter
public final class CustomerPrincipal extends User {

	@Serial
	private static final long serialVersionUID = 1L;

	private final Long customerId;

	public CustomerPrincipal(BankCustomer customer) {
		super(customer.getLoginId(), customer.passwordHash(), customer.getStatus() == CustomerStatus.ACTIVE, true, true,
			true, authorities(customer));

		this.customerId = customer.getId();
	}

	private static List<SimpleGrantedAuthority> authorities(BankCustomer customer) {
		if (customer.getCustomerRole() == CustomerRole.ADMIN) {
			return List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"), new SimpleGrantedAuthority("ROLE_ADMIN"));
		}

		return List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
	}
}