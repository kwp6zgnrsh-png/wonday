package com.wonday.wonbankapi.transfer.service;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository.TransferResultRow;
import com.wonday.wonbankapi.transfer.dto.TransferResultResponse;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
public class TransferQueryService {

	private final BankCustomerRepository customers;
	private final BankTransactionRepository transactions;

	public TransferResultResponse findMyTransfer(@Nullable Long customerId, String transferRef) {
		BankCustomer customer = requireCustomer(customerId);
		String canonicalRef = canonicalReference(transferRef);

		TransferResultRow row = transactions.findOwnedTransferResult(customer.getId(), ClientService.WONBANK,
				TransactionType.TRANSFER, canonicalRef)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "현재 조회 가능한 이체 기록이 없습니다."));

		return TransferResultResponse.from(row);
	}

	private BankCustomer requireCustomer(@Nullable Long customerId) {
		if (customerId == null || customerId <= 0) {
			throw unauthorized();
		}

		BankCustomer customer = customers.findById(customerId).orElseThrow(this::unauthorized);

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이체 결과를 조회할 수 없는 고객 상태입니다.");
		}

		return customer;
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

	private ResponseStatusException unauthorized() {
		return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요.");
	}

	private ResponseStatusException invalidReference() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "이체 참조값은 UUID 형식이어야 합니다.");
	}
}