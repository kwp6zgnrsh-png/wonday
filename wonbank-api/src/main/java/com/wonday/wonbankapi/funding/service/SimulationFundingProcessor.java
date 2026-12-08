package com.wonday.wonbankapi.funding.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.FundingTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.funding.dto.SimulationFundingRequest;
import com.wonday.wonbankapi.funding.dto.SimulationFundingResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

@Service
public class SimulationFundingProcessor {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final BankAccountRepository accounts;
	private final BankCustomerRepository customers;
	private final BankTransactionRepository transactions;
	private final BankEntryRepository entries;
	private final Clock clock;
	private final EntityManager entityManager;
	private final String bankCode;
	private final TransactionOutboxService outboxService;

	public SimulationFundingProcessor(BankAccountRepository accounts, BankCustomerRepository customers,
		BankTransactionRepository transactions, BankEntryRepository entries, TransactionOutboxService outboxService,
		Clock clock, EntityManager entityManager, @Value("${wonbank.account.bank-code}") String bankCode) {
		if (bankCode == null || !bankCode.matches("[0-9]{3}")) {
			throw new IllegalStateException("원뱅킹 은행 코드는 숫자 3자리여야 합니다.");
		}

		this.accounts = accounts;
		this.customers = customers;
		this.transactions = transactions;
		this.entries = entries;
		this.outboxService = outboxService;
		this.clock = clock;
		this.entityManager = entityManager;
		this.bankCode = bankCode;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public SimulationFundingResponse process(SimulationFundingRequest request) {
		Objects.requireNonNull(request, "모의 자금 공급 요청이 필요합니다.");

		FundingTarget target = accounts.findFundingTargetByAccountRef(request.accountRef())
			.orElseThrow(this::unavailable);

		// 보험·급여 처리와 동일하게 고객부터 잠근다.
		BankCustomer owner = customers.findForAccountGrantById(target.getCustomerId()).orElseThrow(this::unavailable);

		// 최초 관리자 조회에서 읽은 엔티티가 남아 있을 수 있다.
		// 고객 잠금을 유지하면서 DB의 현재 상태를 다시 읽는다.
		entityManager.refresh(owner, LockModeType.PESSIMISTIC_WRITE);

		BankAccount account = accounts.findForBalanceChangeById(target.getId()).orElseThrow(this::unavailable);

		if (!Objects.equals(account.getCustomerId(), owner.getId()) || !request.accountRef()
			.equals(account.getAccountRef())) {
			throw unavailable();
		}

		Optional<BankTransaction> existing = transactions.findByClientServiceAndTransactionTypeAndBusinessReference(
			ClientService.WONBANK, TransactionType.MOCK_FUNDING, request.fundingRef());

		if (existing.isPresent()) {
			return replay(existing.get(), account, request);
		}

		validateTarget(account, owner);

		if (request.amount() > Long.MAX_VALUE - account.getBalance()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "계좌의 잔액 한도를 초과할 수 없습니다.");
		}

		BankTransaction transaction = BankTransaction.requestMockFunding(request.fundingRef(), account.getId(),
			request.amount(), nowUtc());

		// 업무 참조값 중복 여부를 잔액 변경 전에 확인한다.
		transaction = transactions.saveAndFlush(transaction);

		account.credit(request.amount());

		transaction.succeed(nowUtc());

		// 관리 상태인 계좌의 잔액 변경도 함께 반영된다.
		transactions.saveAndFlush(transaction);

		entries.saveAndFlush(BankEntry.credit(transaction, transaction.getCompletedAt()));

		outboxService.recordSucceeded(transaction);

		return response(transaction, account);
	}

	private void validateTarget(BankAccount account, BankCustomer owner) {
		if (account.getStatus() != AccountStatus.ACTIVE || !bankCode.equals(account.getBankCode()) || !"KRW".equals(
			account.getCurrency()) || owner.getStatus() != CustomerStatus.ACTIVE) {
			throw unavailable();
		}

		boolean allowed = switch (account.getAccountType()) {
			case CUSTOMER -> owner.getCustomerType() == CustomerType.INDIVIDUAL;

			case INSURER_VERIFICATION, INSURER_OPERATING, REWARD_POOL -> owner.getCustomerType() == CustomerType.CORPORATE;

			default -> false;
		};

		if (!allowed) {
			throw unavailable();
		}
	}

	private SimulationFundingResponse replay(BankTransaction transaction, BankAccount account,
		SimulationFundingRequest request) {
		if (!Objects.equals(transaction.getDestinationAccountId(), account.getId())
			|| transaction.getAmount() != request.amount()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 공급 참조값을 다른 계좌나 금액에 사용할 수 없습니다.");
		}

		if (transaction.getStatus() != Status.SUCCEEDED) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "해당 공급 건은 성공 상태가 아닙니다.");
		}

		return response(transaction, account);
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
}