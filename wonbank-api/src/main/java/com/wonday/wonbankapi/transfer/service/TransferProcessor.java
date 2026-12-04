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
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;
import com.wonday.wonbankapi.transfer.dto.TransferRequest;
import com.wonday.wonbankapi.transfer.dto.TransferResponse;
import com.wonday.wonbankapi.transfer.exception.TransferRejectedException;

@Service
public class TransferProcessor {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final BankAccountRepository accounts;
	private final BankCustomerRepository customers;
	private final BankTransactionRepository transactions;
	private final BankEntryRepository entries;
	private final AccountNumberCrypto accountCrypto;
	private final TransactionOutboxService outboxService;
	private final Clock clock;
	private final String bankCode;

	public TransferProcessor(BankAccountRepository accounts, BankCustomerRepository customers,
		BankTransactionRepository transactions, BankEntryRepository entries, AccountNumberCrypto accountCrypto,
		TransactionOutboxService outboxService, Clock clock, @Value("${wonbank.account.bank-code}") String bankCode) {
		if (bankCode == null || !bankCode.matches("[0-9]{3}")) {
			throw new IllegalStateException("원뱅킹 은행 코드는 숫자 3자리여야 합니다.");
		}

		this.accounts = accounts;
		this.customers = customers;
		this.transactions = transactions;
		this.entries = entries;
		this.accountCrypto = accountCrypto;
		this.outboxService = outboxService;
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

		// 본인 출금 계좌가 없는 경우는 기존 404를 유지한다.
		TransferTarget sourceTarget = accounts.findTargetByAccountRefAndCustomerId(request.sourceAccountRef(),
			customerId).orElseThrow(() -> notFound("출금 계좌"));

		// 수취 계좌 등록 여부를 구분할 수 있는 오류를 반환하지 않는다.
		TransferTarget destinationTarget = accounts.findTargetByBankCodeAndAccountNumberHmac(
			request.destinationBankCode(), destinationHmac).orElseThrow(TransferRejectedException::new);

		Long sourceId = sourceTarget.getId();
		Long destinationId = destinationTarget.getId();

		if (sourceId.equals(destinationId)) {
			throw new TransferRejectedException();
		}

		BankAccount source;
		BankAccount destination;

		// 두 계좌의 ID 오름차순 잠금 규칙을 유지한다.
		if (sourceId < destinationId) {
			source = lockAccount(sourceId);
			destination = lockAccount(destinationId);
		} else {
			destination = lockAccount(destinationId);
			source = lockAccount(sourceId);
		}

		if (!Objects.equals(source.getCustomerId(), customerId)) {
			throw notFound("출금 계좌");
		}

		validateAccount(source);
		validateAccount(destination);

		BankCustomer recipient = Objects.equals(destination.getCustomerId(), sender.getId()) ? sender :
			customers.findById(destination.getCustomerId()).orElseThrow(TransferRejectedException::new);

		if (recipient.getStatus() != CustomerStatus.ACTIVE || recipient.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new TransferRejectedException();
		}

		// 잠금 후 잔액 검증을 유지한다.
		if (source.getBalance() < request.amount()) {
			throw new TransferRejectedException();
		}

		if (request.amount() > Long.MAX_VALUE - destination.getBalance()) {
			throw new TransferRejectedException();
		}

		BankTransaction transaction = BankTransaction.requestTransfer(request.transferRef(), source.getId(),
			destination.getId(), request.amount(), sender.getName(), nowUtc());

		transaction = transactions.saveAndFlush(transaction);

		source.debit(request.amount());
		destination.credit(request.amount());

		transaction.succeed(nowUtc());

		transactions.saveAndFlush(transaction);

		LocalDateTime completedAt = transaction.getCompletedAt();

		entries.saveAllAndFlush(
			List.of(BankEntry.debit(transaction, completedAt), BankEntry.credit(transaction, completedAt)));

		// 이체와 동일한 트랜잭션에 성공 이벤트를 저장한다.
		// 실패하면 잔액·거래·원장·멱등성 기록도 함께 롤백된다.
		outboxService.recordSucceeded(transaction);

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

	private BankAccount lockAccount(Long accountId) {
		return accounts.findForBalanceChangeById(accountId).orElseThrow(TransferRejectedException::new);
	}

	private void validateAccount(BankAccount account) {
		if (account.getAccountType() != AccountType.CUSTOMER || account.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(account.getCurrency()) || !bankCode.equals(account.getBankCode())) {
			throw new TransferRejectedException();
		}
	}

	private ResponseStatusException notFound(String label) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, label + "를 찾을 수 없습니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}