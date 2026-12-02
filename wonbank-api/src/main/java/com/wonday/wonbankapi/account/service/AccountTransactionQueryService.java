package com.wonday.wonbankapi.account.service;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.dto.AccountTransactionPageResponse;
import com.wonday.wonbankapi.account.dto.AccountTransactionResponse;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository.TransactionHistoryRow;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountTransactionQueryService {

	private final BankCustomerRepository customers;
	private final BankAccountRepository accounts;
	private final BankEntryRepository entries;

	@Transactional(readOnly = true)
	public AccountTransactionPageResponse findMyTransactions(Long customerId, String accountRef, Long cursor,
		int size) {
		if (size < 1 || size > 100) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 개수는 1~100이어야 합니다.");
		}

		if (cursor != null && cursor <= 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 커서는 양수여야 합니다.");
		}

		String canonicalRef = canonicalReference(accountRef);

		BankCustomer customer = customers.findById(customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

		if (customer.getStatus() != CustomerStatus.ACTIVE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이용할 수 없는 고객 상태입니다.");
		}

		BankAccount account = accounts.findByAccountRefAndCustomerId(canonicalRef, customer.getId())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "계좌를 찾을 수 없습니다."));

		// 한 건 더 읽어서 다음 페이지 존재 여부를 판단한다.
		List<TransactionHistoryRow> rows = entries.findHistory(account.getId(), customer.getId(), cursor,
			Status.SUCCEEDED, PageRequest.of(0, size + 1));

		boolean hasNext = rows.size() > size;

		List<TransactionHistoryRow> visibleRows = hasNext ? rows.subList(0, size) : rows;

		List<AccountTransactionResponse> transactions = visibleRows.stream()
			.map(AccountTransactionResponse::from)
			.toList();

		Long nextCursor = hasNext ? visibleRows.getLast().getEntryId() : null;

		return new AccountTransactionPageResponse(transactions, nextCursor, hasNext);
	}

	private String canonicalReference(String value) {
		if (value == null) {
			throw invalidReference();
		}

		try {
			String canonical = UUID.fromString(value).toString();

			if (!canonical.equalsIgnoreCase(value)) {
				throw invalidReference();
			}

			return canonical;
		} catch (IllegalArgumentException exception) {
			throw invalidReference();
		}
	}

	private ResponseStatusException invalidReference() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "계좌 참조값은 UUID 형식이어야 합니다.");
	}
}