package com.wonday.wonbankapi.funding.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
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
import com.wonday.wonbankapi.funding.dto.SimulationFundingRequest;
import com.wonday.wonbankapi.funding.dto.SimulationFundingResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@Service
public class SimulationFundingProcessor {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final BankAccountRepository accounts;
	private final BankCustomerRepository customers;
	private final BankTransactionRepository transactions;
	private final BankEntryRepository entries;
	private final Clock clock;
	private final String targetAccountRef;

	public SimulationFundingProcessor(BankAccountRepository accounts, BankCustomerRepository customers,
		BankTransactionRepository transactions, BankEntryRepository entries, Clock clock,
		@Value("${wonbank.one-won.source-account-ref:}") String targetAccountRef) {
		this.accounts = accounts;
		this.customers = customers;
		this.transactions = transactions;
		this.entries = entries;
		this.clock = clock;
		this.targetAccountRef = normalizeConfiguredRef(targetAccountRef);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public SimulationFundingResponse process(SimulationFundingRequest request) {
		Objects.requireNonNull(request, "모의 자금 공급 요청이 필요합니다.");

		if (targetAccountRef.isEmpty()) {
			throw unavailable();
		}

		TransferTarget target = accounts.findTargetByAccountRef(targetAccountRef).orElseThrow(this::unavailable);

		BankAccount account = accounts.findForBalanceChangeById(target.getId()).orElseThrow(this::unavailable);

		// 입금 대상 계좌를 잠근 뒤 기존 공급 건을 조회한다.
		Optional<BankTransaction> existing = transactions.findByClientServiceAndTransactionTypeAndBusinessReference(
			ClientService.WONBANK, TransactionType.MOCK_FUNDING, request.fundingRef());

		if (existing.isPresent()) {
			return replay(existing.get(), account, request);
		}

		validateTarget(account);

		if (request.amount() > Long.MAX_VALUE - account.getBalance()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "계좌의 잔액 한도를 초과할 수 없습니다.");
		}

		BankTransaction transaction = BankTransaction.requestMockFunding(request.fundingRef(), account.getId(),
			request.amount(), nowUtc());

		// 업무 참조값 중복 여부를 잔액 변경 전에 확인한다.
		transaction = transactions.saveAndFlush(transaction);

		account.credit(request.amount());

		transaction.succeed(nowUtc());

		// 계좌는 관리 상태이므로 잔액 변경도 함께 flush된다.
		transactions.saveAndFlush(transaction);

		entries.saveAndFlush(BankEntry.credit(transaction, transaction.getCompletedAt()));

		return response(transaction, account);
	}

	private SimulationFundingResponse replay(BankTransaction transaction, BankAccount account, SimulationFundingRequest request) {
		if (!Objects.equals(transaction.getDestinationAccountId(), account.getId())
			|| transaction.getAmount() != request.amount()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 공급 참조값을 다른 계좌나 금액에 사용할 수 없습니다.");
		}

		if (transaction.getStatus() != Status.SUCCEEDED) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "해당 공급 건은 성공 상태가 아닙니다.");
		}

		// 이미 성공한 공급 건은 현재 잔액을 변경하지 않는다.
		return response(transaction, account);
	}

	private void validateTarget(BankAccount account) {
		if (account.getAccountType() != AccountType.INSURER_VERIFICATION || account.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(account.getCurrency())) {
			throw unavailable();
		}

		BankCustomer owner = customers.findById(account.getCustomerId()).orElseThrow(this::unavailable);

		if (owner.getCustomerType() != CustomerType.CORPORATE || owner.getStatus() != CustomerStatus.ACTIVE) {
			throw unavailable();
		}
	}

	private SimulationFundingResponse response(BankTransaction transaction, BankAccount account) {
		LocalDateTime completedAt = Objects.requireNonNull(transaction.getCompletedAt(), "성공한 거래의 완료 시각이 필요합니다.");

		return new SimulationFundingResponse(transaction.getBusinessReference(), transaction.getTransactionRef(),
			account.getAccountRef(), transaction.getAmount(), transaction.getCurrency(),
			completedAt.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private ResponseStatusException unavailable() {
		return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "현재 모의 자금 공급 계좌를 사용할 수 없습니다.");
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
			throw new IllegalStateException("WONBANK_ONE_WON_SOURCE_ACCOUNT_REF는 UUID 형식이어야 합니다.", exception);
		}
	}
}