package com.wonday.wonbankapi.admin.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountRequest;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountResponse;
import com.wonday.wonbankapi.insurer.service.InsurerOperatingAccountService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AdminInsurerOperatingAccountService {

	private final BankCustomerRepository customers;
	private final InsurerOperatingAccountService accountService;

	public InsurerOperatingAccountResponse create(Long administratorId, InsurerOperatingAccountRequest request) {
		requireAdministrator(administratorId);
		return accountService.create(request);
	}

	public InsurerOperatingAccountResponse createRewardPool(Long administratorId, InsurerOperatingAccountRequest request) {
		requireAdministrator(administratorId);
		return accountService.createRewardPool(request);
	}

	private void requireAdministrator(Long administratorId) {
		if (administratorId == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
		}

		BankCustomer administrator = customers.findById(administratorId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

		if (administrator.getStatus() != CustomerStatus.ACTIVE
			|| administrator.getCustomerRole() != CustomerRole.ADMIN) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다.");
		}

	}
}
