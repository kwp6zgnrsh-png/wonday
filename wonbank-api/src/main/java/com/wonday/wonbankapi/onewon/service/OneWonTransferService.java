package com.wonday.wonbankapi.onewon.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.TransferTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@Service
public class OneWonTransferService {

	private final BankAccountRepository accounts;
	private final BankCustomerRepository customers;
	private final BankTransactionRepository transactions;
	private final BankEntryRepository entries;
	private final Clock clock;
	private final String sourceAccountRef;
	private final TransactionOutboxService outboxService;

	public OneWonTransferService(
		BankAccountRepository accounts,
		BankCustomerRepository customers,
		BankTransactionRepository transactions,
		BankEntryRepository entries,
		TransactionOutboxService outboxService,
		Clock clock,
		@Value("${wonbank.one-won.source-account-ref:}") String sourceAccountRef
	) {
		this.accounts = accounts;
		this.customers = customers;
		this.transactions = transactions;
		this.entries = entries;
		this.outboxService = outboxService;
		this.clock = clock;
		this.sourceAccountRef = normalizeConfiguredRef(sourceAccountRef);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public BankTransaction transfer(ClientService clientService, String verificationRef, Long expectedCustomerId,
		Long destinationAccountId, String depositorName) {
		if (clientService != ClientService.FARM && clientService != ClientService.INSURANCE) {
			throw new IllegalArgumentException("농업 또는 보험 서비스만 인증 입금을 요청할 수 있습니다.");
		}

		if (expectedCustomerId == null || expectedCustomerId <= 0 || destinationAccountId == null
			|| destinationAccountId <= 0) {
			throw new IllegalArgumentException("유효한 고객·입금 계좌 ID가 필요합니다.");
		}

		if (sourceAccountRef.isEmpty()) {
			throw unavailable();
		}

		TransferTarget sourceTarget = accounts.findTargetByAccountRef(sourceAccountRef).orElseThrow(this::unavailable);

		Long sourceAccountId = sourceTarget.getId();

		if (sourceAccountId.equals(destinationAccountId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "인증 출금 계좌를 입금 대상으로 사용할 수 없습니다.");
		}

		BankAccount source;
		BankAccount destination;

		// 여러 이체가 겹쳐도 계좌 잠금 순서를 동일하게 유지한다.
		if (sourceAccountId < destinationAccountId) {
			source = lockSource(sourceAccountId);
			destination = lockDestination(destinationAccountId);
		} else {
			destination = lockDestination(destinationAccountId);
			source = lockSource(sourceAccountId);
		}

		validateSource(source);
		validateDestination(destination, expectedCustomerId);

		if (source.getBalance() < 1L) {
			throw unavailable();
		}

		if (destination.getBalance() == Long.MAX_VALUE) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "입금 대상 계좌에 인증 금액을 입금할 수 없습니다.");
		}

		BankTransaction transaction = BankTransaction.requestOneWonVerification(clientService, verificationRef,
			source.getId(), destination.getId(), depositorName, nowUtc());

		// 업무 참조값 UNIQUE 제약을 잔액 변경 전에 확인한다.
		transaction = transactions.saveAndFlush(transaction);

		source.debit(1L);
		destination.credit(1L);

		transaction.succeed(nowUtc());

		// 관리 중인 두 계좌의 잔액 변경도 함께 flush된다.
		transactions.saveAndFlush(transaction);

		LocalDateTime recordedAt = transaction.getCompletedAt();

		entries.saveAllAndFlush(
			List.of(BankEntry.debit(transaction, recordedAt), BankEntry.credit(transaction, recordedAt)));

		outboxService.recordSucceeded(transaction);

		return transaction;
	}

	private BankAccount lockSource(Long accountId) {
		return accounts.findForBalanceChangeById(accountId).orElseThrow(this::unavailable);
	}

	private BankAccount lockDestination(Long accountId) {
		return accounts.findForBalanceChangeById(accountId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "인증 대상 계좌를 찾을 수 없습니다."));
	}

	private void validateSource(BankAccount source) {
		if (source.getAccountType() != AccountType.INSURER_VERIFICATION || source.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(source.getCurrency())) {
			throw unavailable();
		}

		BankCustomer owner = customers.findById(source.getCustomerId()).orElseThrow(this::unavailable);

		if (owner.getCustomerType() != CustomerType.CORPORATE || owner.getStatus() != CustomerStatus.ACTIVE) {
			throw unavailable();
		}
	}

	private void validateDestination(BankAccount destination, Long expectedCustomerId) {
		if (!destination.getCustomerId().equals(expectedCustomerId)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "인증 대상 계좌의 소유자가 일치하지 않습니다.");
		}

		if (destination.getAccountType() != AccountType.CUSTOMER || destination.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(destination.getCurrency())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "인증 입금을 받을 수 없는 계좌입니다.");
		}
	}

	private ResponseStatusException unavailable() {
		return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "현재 인증 입금을 처리할 수 없습니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private static String normalizeConfiguredRef(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}

		try {
			String canonical = UUID.fromString(value).toString();

			if (!canonical.equalsIgnoreCase(value)) {
				throw new IllegalArgumentException();
			}

			return canonical;
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException("WONBANK_ONE_WON_SOURCE_ACCOUNT_REF는 UUID 형식이어야 합니다.");
		}
	}
}