package com.wonday.wonbankapi.insurer.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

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
import com.wonday.wonbankapi.insurer.dto.InsurerVerificationAccountRequest;
import com.wonday.wonbankapi.insurer.dto.InsurerVerificationAccountResponse;
import com.wonday.wonbankapi.insurer.exception.InsurerAccountConflictException;

@Service
public class InsurerVerificationAccountService {

	private static final int MAX_ATTEMPTS = 3;

	private final BankCustomerRepository customers;
	private final BankAccountRepository accounts;
	private final PasswordEncoder passwordEncoder;
	private final AccountNumberGenerator numberGenerator;
	private final AccountNumberCrypto accountCrypto;
	private final Clock clock;
	private final String bankCode;
	private final TransactionTemplate transaction;

	public InsurerVerificationAccountService(BankCustomerRepository customers, BankAccountRepository accounts,
		PasswordEncoder passwordEncoder, AccountNumberGenerator numberGenerator, AccountNumberCrypto accountCrypto,
		Clock clock, PlatformTransactionManager transactionManager,
		@Value("${wonbank.account.bank-code}") String bankCode) {
		this.customers = customers;
		this.accounts = accounts;
		this.passwordEncoder = passwordEncoder;
		this.numberGenerator = numberGenerator;
		this.accountCrypto = accountCrypto;
		this.clock = clock;

		if (bankCode == null || !bankCode.matches("[0-9]{3}")) {
			throw new IllegalStateException("원뱅킹 은행 코드는 숫자 3자리여야 합니다.");
		}

		this.bankCode = bankCode;

		this.transaction = new TransactionTemplate(transactionManager);
		this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
	}

	public InsurerVerificationAccountResponse create(InsurerVerificationAccountRequest request) {
		Objects.requireNonNull(request, "보험사 계좌 생성 요청이 필요합니다.");

		for (int attempt = 0; ; attempt++) {
			try {
				return Objects.requireNonNull(transaction.execute(status -> createInTransaction(request)));
			} catch (DataIntegrityViolationException exception) {
				boolean retryable = hasConstraint(exception, "uq_bank_customer_login") || hasConstraint(exception,
					"uq_bank_account_number");

				if (!retryable || attempt >= MAX_ATTEMPTS - 1) {
					throw exception;
				}

				// 실패한 트랜잭션이 롤백된 뒤 새 트랜잭션에서 다시 조회한다.
			}
		}
	}

	private InsurerVerificationAccountResponse createInTransaction(InsurerVerificationAccountRequest request) {
		Optional<BankCustomer> existing = customers.findForProvisioningByLoginId(request.loginId());

		BankCustomer customer;

		if (existing.isPresent()) {
			customer = existing.get();
			validateExistingCustomer(customer, request);
		} else {
			String passwordHash = passwordEncoder.encode(request.password());

			customer = customers.saveAndFlush(
				BankCustomer.createCorporateCustomer(request.loginId(), passwordHash, request.name(), request.phone(),
					nowUtc()));
		}

		// 기존 고객은 잠금 조회했고, 신규 고객은 INSERT로 잠금을 보유한다.
		List<BankAccount> existingAccounts = accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(customer.getId(),
			AccountType.INSURER_VERIFICATION);

		if (existingAccounts.size() > 1) {
			throw new InsurerAccountConflictException("보험사 인증 전용 계좌가 여러 개입니다. 기존 데이터를 확인해 주세요.");
		}

		if (!existingAccounts.isEmpty()) {
			BankAccount account = existingAccounts.getFirst();

			if (account.getStatus() != AccountStatus.ACTIVE || !"KRW".equals(account.getCurrency()) || !bankCode.equals(
				account.getBankCode())) {
				throw new InsurerAccountConflictException("기존 인증 전용 계좌를 사용할 수 없습니다.");
			}

			return response(customer, account, false);
		}

		String accountNumber = numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT);

		String ciphertext = accountCrypto.encrypt(bankCode, accountNumber);
		String hmac = accountCrypto.fingerprint(bankCode, accountNumber);
		String lastFour = accountNumber.substring(accountNumber.length() - 4);

		BankAccount account = accounts.saveAndFlush(
			BankAccount.openInsurerVerificationAccount(customer, bankCode, ciphertext, hmac, lastFour, nowUtc()));

		return response(customer, account, true);
	}

	private void validateExistingCustomer(BankCustomer customer, InsurerVerificationAccountRequest request) {
		if (customer.getCustomerType() != CustomerType.CORPORATE || customer.getStatus() != CustomerStatus.ACTIVE) {
			throw new InsurerAccountConflictException("해당 로그인 ID의 고객은 활성 법인 고객이 아닙니다.");
		}

		if (!passwordEncoder.matches(request.password(), customer.passwordHash())) {
			throw new InsurerAccountConflictException("기존 법인 고객의 비밀번호가 일치하지 않습니다.");
		}

		if (!request.name().equals(customer.getName()) || !Objects.equals(request.phone(), customer.getPhone())) {
			throw new InsurerAccountConflictException("기존 법인 고객의 이름 또는 전화번호가 일치하지 않습니다.");
		}
	}

	private InsurerVerificationAccountResponse response(BankCustomer customer, BankAccount account,
		boolean accountCreated) {
		return new InsurerVerificationAccountResponse(customer.getCustomerRef(), account.getAccountRef(),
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