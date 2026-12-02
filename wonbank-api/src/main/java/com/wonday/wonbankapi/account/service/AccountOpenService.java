package com.wonday.wonbankapi.account.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.dto.AccountOpenResponse;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

@Service
public class AccountOpenService {

	private final BankAccountRepository accounts;
	private final BankCustomerRepository customers;
	private final AccountNumberGenerator numberGenerator;
	private final AccountNumberCrypto numberCrypto;
	private final Clock clock;
	private final String bankCode;

	public AccountOpenService(BankAccountRepository accounts, BankCustomerRepository customers,
		AccountNumberGenerator numberGenerator, AccountNumberCrypto numberCrypto, Clock clock,
		@Value("${wonbank.account.bank-code}") String bankCode) {
		this.accounts = accounts;
		this.customers = customers;
		this.numberGenerator = numberGenerator;
		this.numberCrypto = numberCrypto;
		this.clock = clock;

		if (!bankCode.matches("[0-9]{3}")) {
			throw new IllegalStateException("원뱅킹 은행 코드는 숫자 3자리여야 합니다.");
		}

		this.bankCode = bankCode;
	}

	@Transactional
	public AccountOpenResponse open(Long customerId) {
		BankCustomer customer = customers.findById(customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

		if (customer.getStatus() != CustomerStatus.ACTIVE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이용할 수 없는 고객 상태입니다.");
		}

		if (customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "개인 고객만 이용할 수 있는 계좌 개설입니다.");
		}

		String accountNumber = numberGenerator.generate(DepositType.SAVINGS_DEPOSIT);

		String fingerprint = numberCrypto.fingerprint(bankCode, accountNumber);

		String ciphertext = numberCrypto.encrypt(bankCode, accountNumber);

		String lastFour = accountNumber.substring(accountNumber.length() - 4);

		OffsetDateTime now = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime nowUtc = now.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		BankAccount account = BankAccount.openCustomerAccount(customer.getId(), bankCode, ciphertext, fingerprint, lastFour, nowUtc);

		BankAccount savedAccount = accounts.saveAndFlush(account);

		return AccountOpenResponse.from(savedAccount, accountNumber);
	}
}