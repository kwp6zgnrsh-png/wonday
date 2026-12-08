package com.wonday.wonbankapi.insurer.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountRequest;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountResponse;
import com.wonday.wonbankapi.insurer.exception.InsurerAccountConflictException;

@Service
public class InsurerOperatingAccountService {

	private static final int MAX_ATTEMPTS = 3;

	private final BankCustomerRepository customers;
	private final BankAccountRepository accounts;
	private final AccountNumberGenerator numberGenerator;
	private final AccountNumberCrypto accountCrypto;
	private final Clock clock;
	private final String bankCode;
	private final TransactionTemplate transaction;

	public InsurerOperatingAccountService(BankCustomerRepository customers, BankAccountRepository accounts,
		AccountNumberGenerator numberGenerator, AccountNumberCrypto accountCrypto, Clock clock,
		PlatformTransactionManager transactionManager, @Value("${wonbank.account.bank-code}") String bankCode) {
		if (bankCode == null || !bankCode.matches("[0-9]{3}")) {
			throw new IllegalStateException("원뱅킹 은행 코드는 숫자 3자리여야 합니다.");
		}

		this.customers = customers;
		this.accounts = accounts;
		this.numberGenerator = numberGenerator;
		this.accountCrypto = accountCrypto;
		this.clock = clock;
		this.bankCode = bankCode;

		this.transaction = new TransactionTemplate(transactionManager);
		this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
	}

	public InsurerOperatingAccountResponse create(InsurerOperatingAccountRequest request) {
		return create(request, AccountType.INSURER_OPERATING);
	}

	public InsurerOperatingAccountResponse createRewardPool(InsurerOperatingAccountRequest request) {
		return create(request, AccountType.REWARD_POOL);
	}

	private InsurerOperatingAccountResponse create(InsurerOperatingAccountRequest request, AccountType type) {
		Objects.requireNonNull(request, "보험사 공용 계좌 생성 요청이 필요합니다.");

		for (int attempt = 0; ; attempt++) {
			try {
				return Objects.requireNonNull(transaction.execute(status -> createInTransaction(request, type)));
			} catch (DataIntegrityViolationException exception) {
				boolean retryable = hasConstraint(exception, "uq_bank_account_number");

				if (!retryable || attempt >= MAX_ATTEMPTS - 1) {
					throw exception;
				}

				// 실패한 트랜잭션 롤백 후 새 트랜잭션에서 다시 시도한다.
			}
		}
	}

	private InsurerOperatingAccountResponse createInTransaction(InsurerOperatingAccountRequest request, AccountType type) {
		BankCustomer owner = customers.findForProvisioningByCustomerRef(request.customerRef())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "보험사 고객을 찾을 수 없습니다."));

		if (owner.getCustomerType() != CustomerType.CORPORATE || owner.getStatus() != CustomerStatus.ACTIVE) {
			throw new InsurerAccountConflictException("활성 법인 고객만 보험사 공용 계좌를 생성할 수 있습니다.");
		}

		List<BankAccount> existingAccounts = accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(owner.getId(),
			type);

		if (existingAccounts.size() > 1) {
			throw new InsurerAccountConflictException("보험사 공용 계좌가 여러 개입니다. 기존 데이터를 확인해 주세요.");
		}

		if (!existingAccounts.isEmpty()) {
			BankAccount existing = existingAccounts.getFirst();

			if (existing.getStatus() != AccountStatus.ACTIVE || !"KRW".equals(existing.getCurrency())
				|| !bankCode.equals(existing.getBankCode())) {
				throw new InsurerAccountConflictException("기존 보험사 공용 계좌를 사용할 수 없습니다.");
			}

			return response(owner, existing, false);
		}

		String number = numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT);

		String ciphertext = accountCrypto.encrypt(bankCode, number);
		String hmac = accountCrypto.fingerprint(bankCode, number);
		String lastFour = number.substring(number.length() - 4);
		BankAccount account = type == AccountType.REWARD_POOL
			? BankAccount.openRewardPoolAccount(owner, bankCode, ciphertext, hmac, lastFour, nowUtc())
			: BankAccount.openInsurerOperatingAccount(owner, bankCode, ciphertext, hmac, lastFour, nowUtc());

		account = accounts.saveAndFlush(account);

		return response(owner, account, true);
	}

	private InsurerOperatingAccountResponse response(BankCustomer owner, BankAccount account, boolean accountCreated) {
		return new InsurerOperatingAccountResponse(owner.getCustomerRef(), account.getAccountRef(),
			account.getBankCode(), account.getLastFour(), accountCreated);
	}

	private boolean hasConstraint(Throwable exception, String expected) {
		for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException violation) {
				String name = violation.getConstraintName();

				if (name == null) {
					continue;
				}

				String normalized = name.replace("`", "").replace("'", "").replace("\"", "");

				if (normalized.equals(expected) || normalized.endsWith("." + expected)) {
					return true;
				}
			}
		}

		return false;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}