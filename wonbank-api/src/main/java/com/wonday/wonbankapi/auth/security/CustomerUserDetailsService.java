package com.wonday.wonbankapi.auth.security;

import org.jspecify.annotations.NullMarked;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

import lombok.RequiredArgsConstructor;

@Service
@NullMarked
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerUserDetailsService implements UserDetailsService {

	private final BankCustomerRepository customers;

	@Override
	public UserDetails loadUserByUsername(String username) {
		BankCustomer customer = customers.findByLoginId(username)
			.orElseThrow(() -> new UsernameNotFoundException("고객을 찾을 수 없습니다."));

		return new CustomerPrincipal(customer);
	}
}