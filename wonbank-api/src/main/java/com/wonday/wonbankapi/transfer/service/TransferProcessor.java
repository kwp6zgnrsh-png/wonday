package com.wonday.wonbankapi.transfer.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.TransferTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;
import com.wonday.wonbankapi.transfer.dto.TransferRequest;
import com.wonday.wonbankapi.transfer.dto.TransferResponse;

@Service
public class TransferProcessor {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final BankAccountRepository accounts;
	private final BankCustomerRepository customers;
	private final BankTransactionRepository transactions;
	private final BankEntryRepository entries;
	private final AccountNumberCrypto accountCrypto;
	private final Clock clock;
	private final String bankCode;

	public TransferProcessor(BankAccountRepository accounts, BankCustomerRepository customers,
		BankTransactionRepository transactions, BankEntryRepository entries, AccountNumberCrypto accountCrypto,
		Clock clock, @Value("${wonbank.account.bank-code}") String bankCode) {
		if (bankCode == null || !bankCode.matches("[0-9]{3}")) {
			throw new IllegalStateException("원뱅킹 은행 코드는 숫자 3자리여야 합니다.");
		}

		this.accounts = accounts;
		this.customers = customers;
		this.transactions = transactions;
		this.entries = entries;
		this.accountCrypto = accountCrypto;
		this.clock = clock;
		this.bankCode = bankCode;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public TransferResponse process(Long customerId, TransferRequest request) {
		Objects.requireNonNull(request, "이체 요청이 필요합니다.");

		BankCustomer sender = requireSender(customerId);

		if (!bankCode.equals(request.destinationBankCode())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "현재 원뱅킹 내부 계좌 이체만 지원합니다.");
		}

		String destinationHmac = destinationFingerprint(request);

		TransferTarget sourceTarget = accounts.findTargetByAccountRefAndCustomerId(request.sourceAccountRef(),
			customerId).orElseThrow(() -> notFound("출금 계좌"));

		TransferTarget destinationTarget = accounts.findTargetByBankCodeAndAccountNumberHmac(
			request.destinationBankCode(), destinationHmac).orElseThrow(() -> notFound("입금 계좌"));

		Long sourceId = sourceTarget.getId();
		Long destinationId = destinationTarget.getId();

		if (sourceId.equals(destinationId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 계좌로 이체할 수 없습니다.");
		}

		BankAccount source;
		BankAccount destination;

		// 계좌 엔티티는 잠금을 획득하면서 처음 조회한다.
		if (sourceId < destinationId) {
			source = lockAccount(sourceId, "출금 계좌");
			destination = lockAccount(destinationId, "입금 계좌");
		} else {
			destination = lockAccount(destinationId, "입금 계좌");
			source = lockAccount(sourceId, "출금 계좌");
		}

		// 잠금을 획득한 계좌에 대해 소유권을 다시 검사한다.
		if (!Objects.equals(source.getCustomerId(), customerId)) {
			throw notFound("출금 계좌");
		}

		validateAccount(source, "출금 계좌");
		validateAccount(destination, "입금 계좌");

		BankCustomer recipient = Objects.equals(destination.getCustomerId(), sender.getId()) ? sender :
			customers.findById(destination.getCustomerId()).orElseThrow(() -> notFound("입금 계좌"));

		if (recipient.getStatus() != CustomerStatus.ACTIVE || recipient.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이체를 받을 수 없는 계좌입니다.");
		}

		if (source.getBalance() < request.amount()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "출금 계좌의 잔액이 부족합니다.");
		}

		if (request.amount() > Long.MAX_VALUE - destination.getBalance()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "입금 계좌의 잔액 한도를 초과합니다.");
		}

		BankTransaction transaction = BankTransaction.requestTransfer(request.transferRef(), source.getId(),
			destination.getId(), request.amount(), sender.getName(), nowUtc());

		// 업무 참조값의 유일성 제약을 잔액 변경 전에 확인한다.
		transaction = transactions.saveAndFlush(transaction);

		source.debit(request.amount());
		destination.credit(request.amount());

		transaction.succeed(nowUtc());

		// 관리 상태인 두 계좌의 잔액 변경도 함께 flush된다.
		transactions.saveAndFlush(transaction);

		LocalDateTime completedAt = transaction.getCompletedAt();

		entries.saveAllAndFlush(
			List.of(BankEntry.debit(transaction, completedAt), BankEntry.credit(transaction, completedAt)));

		return new TransferResponse(request.transferRef(), transaction.getTransactionRef(), source.getAccountRef(),
			destination.getBankCode(), destination.getLastFour(), transaction.getAmount(), transaction.getCurrency(),
			completedAt.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET));
	}

	private BankCustomer requireSender(Long customerId) {
		if (customerId == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
		}

		BankCustomer sender = customers.findById(customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

		if (sender.getStatus() != CustomerStatus.ACTIVE || sender.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이체를 요청할 수 없는 고객 상태입니다.");
		}

		return sender;
	}

	private String destinationFingerprint(TransferRequest request) {
		try {
			return accountCrypto.fingerprint(request.destinationBankCode(), request.destinationAccountNumber());
		} catch (IllegalArgumentException exception) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "입금 계좌번호 형식을 확인해 주세요.");
		}
	}

	private BankAccount lockAccount(Long accountId, String label) {
		return accounts.findForBalanceChangeById(accountId).orElseThrow(() -> notFound(label));
	}

	private void validateAccount(BankAccount account, String label) {
		if (account.getAccountType() != AccountType.CUSTOMER || account.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(account.getCurrency()) || !bankCode.equals(account.getBankCode())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, label + "를 이체에 사용할 수 없습니다.");
		}
	}

	private ResponseStatusException notFound(String label) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, label + "를 찾을 수 없습니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}