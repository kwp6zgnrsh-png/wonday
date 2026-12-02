package com.wonday.wonbankapi.account.service;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.dto.AccountSummaryResponse;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AccountQueryService {

	private final BankAccountRepository accounts;
	private final BankCustomerRepository customers;

	public List<AccountSummaryResponse> findMyAccounts(Long customerId) {
		BankCustomer customer = customers.findById(customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

		if (customer.getStatus() != CustomerStatus.ACTIVE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이용할 수 없는 고객 상태입니다.");
		}

		List<BankAccount> customerAccounts = accounts.findAllByCustomerIdOrderByIdDesc(customer.getId());

		return customerAccounts.stream().map(AccountSummaryResponse::from).toList();
	}
}