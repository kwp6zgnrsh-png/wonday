package com.wonday.wonbankapi.accountgrant.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.AccountRefView;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantResponse;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountGrantQueryService {

	private final BankCustomerRepository customers;
	private final AccountAccessGrantRepository grants;
	private final BankAccountRepository accounts;

	@Transactional(readOnly = true)
	public List<AccountGrantResponse> findMyGrants(Long customerId) {
		BankCustomer customer = customers.findById(customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."));

		if (customer.getStatus() != BankCustomer.CustomerStatus.ACTIVE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "사용할 수 없는 고객입니다.");
		}

		List<AccountAccessGrant> customerGrants = grants.findByCustomerIdOrderByIdDesc(customerId);

		if (customerGrants.isEmpty()) {
			return List.of();
		}

		List<Long> accountIds = customerGrants.stream().map(AccountAccessGrant::getAccountId).distinct().toList();

		Map<Long, String> accountRefs = accounts.findByCustomerIdAndIdIn(customerId, accountIds)
			.stream()
			.collect(Collectors.toMap(AccountRefView::getId, AccountRefView::getAccountRef));

		return customerGrants.stream().map(grant -> {
			String accountRef = accountRefs.get(grant.getAccountId());

			if (accountRef == null) {
				throw new IllegalStateException("동의에 연결된 본인 계좌를 찾을 수 없습니다.");
			}

			return AccountGrantResponse.from(grant, accountRef);
		}).toList();
	}
}