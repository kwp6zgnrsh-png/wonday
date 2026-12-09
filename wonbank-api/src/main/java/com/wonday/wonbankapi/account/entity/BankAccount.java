package com.wonday.wonbankapi.account.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import com.wonday.wonbankapi.account.exception.AccountBalanceException;
import com.wonday.wonbankapi.account.exception.AccountBalanceException.Reason;
import com.wonday.wonbankapi.customer.entity.BankCustomer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "bank_account")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BankAccount {

	public enum AccountType {
		CUSTOMER, INSURER_COLLECTION, INSURER_PAYOUT, REWARD_POOL, SYSTEM, INSURER_VERIFICATION, INSURER_OPERATING
	}

	public enum AccountStatus {
		ACTIVE, SUSPENDED, CLOSED
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Getter
	private Long id;

	@Column(name = "account_ref", nullable = false, length = 36, columnDefinition = "char(36)")
	@Getter
	private String accountRef;

	@Column(name = "customer_id", nullable = false)
	@Getter
	private Long customerId;

	@Column(name = "bank_code", nullable = false, length = 3, columnDefinition = "char(3)")
	@Getter
	private String bankCode;

	@Column(name = "account_number_ciphertext", nullable = false, length = 512)
	private String accountNumberCiphertext;

	@Column(name = "account_number_hmac", nullable = false, length = 64, columnDefinition = "char(64)")
	private String accountNumberHmac;

	@Column(name = "last_four", nullable = false, length = 4)
	@Getter
	private String lastFour;

	@Enumerated(EnumType.STRING)
	@Column(name = "account_type", nullable = false, length = 24)
	@Getter
	private AccountType accountType;

	@Column(nullable = false, length = 3, columnDefinition = "char(3)")
	@Getter
	private String currency;

	@Column(nullable = false)
	@Getter
	private long balance;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	@Getter
	private AccountStatus status;

	@Version
	@Column(nullable = false)
	private long version;

	@Column(name = "opened_at", nullable = false)
	@Getter
	private LocalDateTime openedAt;

	@Column(name = "closed_at")
	private LocalDateTime closedAt;

	public static BankAccount openCustomerAccount(Long customerId, String bankCode, String accountNumberCiphertext,
		String accountNumberHmac, String lastFour, LocalDateTime nowUtc) {
		BankAccount account = new BankAccount();

		account.accountRef = UUID.randomUUID().toString();
		account.customerId = customerId;
		account.bankCode = bankCode;
		account.accountNumberCiphertext = accountNumberCiphertext;
		account.accountNumberHmac = accountNumberHmac;
		account.lastFour = lastFour;
		account.accountType = AccountType.CUSTOMER;
		account.currency = "KRW";
		account.balance = 0L;
		account.status = AccountStatus.ACTIVE;
		account.openedAt = nowUtc;

		return account;
	}

    /** USD balances use cents; existing KRW accounts continue to use whole won. */
    public static BankAccount openUsdAccount(BankCustomer owner, String bankCode, String ciphertext,
        String hmac, String lastFour, LocalDateTime nowUtc) {
        if (owner == null || owner.getId() == null || owner.getCustomerType() != BankCustomer.CustomerType.INDIVIDUAL
            || owner.getStatus() != BankCustomer.CustomerStatus.ACTIVE || owner.getNationalityType() != BankCustomer.NationalityType.FOREIGN) {
            throw new IllegalArgumentException("활성 외국인 개인 회원만 USD 계좌를 개설할 수 있습니다.");
        }
        BankAccount account = openCustomerAccount(owner.getId(), bankCode, ciphertext, hmac, lastFour, nowUtc);
        account.currency = "USD";
        return account;
    }

	public void credit(long amount) {
		validateAmount(amount);
		requireActive();

		long updatedBalance;

		try {
			updatedBalance = Math.addExact(balance, amount);
		} catch (ArithmeticException exception) {
			throw new AccountBalanceException(Reason.BALANCE_LIMIT_EXCEEDED);
		}

		balance = updatedBalance;
	}

	public void debit(long amount) {
		validateAmount(amount);
		requireActive();

		if (balance < amount) {
			throw new AccountBalanceException(Reason.INSUFFICIENT_BALANCE);
		}

		balance -= amount;
	}

	public static BankAccount openInsurerVerificationAccount(BankCustomer owner, String bankCode,
		String accountNumberCiphertext, String accountNumberHmac, String lastFour, LocalDateTime nowUtc) {
		if (owner == null || owner.getId() == null || owner.getId() <= 0) {
			throw new IllegalArgumentException("저장된 보험사 고객이 필요합니다.");
		}

		if (owner.getCustomerType() != BankCustomer.CustomerType.CORPORATE
			|| owner.getStatus() != BankCustomer.CustomerStatus.ACTIVE) {
			throw new IllegalStateException("활성 법인 고객만 인증 전용 계좌를 개설할 수 있습니다.");
		}

		if (bankCode == null || !bankCode.matches("[0-9]{3}")) {
			throw new IllegalArgumentException("은행 코드는 숫자 3자리여야 합니다.");
		}

		if (accountNumberCiphertext == null || accountNumberCiphertext.isBlank()
			|| accountNumberCiphertext.length() > 512) {
			throw new IllegalArgumentException("유효한 계좌번호 암호문이 필요합니다.");
		}

		if (accountNumberHmac == null || !accountNumberHmac.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("계좌번호 검색값은 소문자 16진수 64자리여야 합니다.");
		}

		if (lastFour == null || !lastFour.matches("[0-9]{4}")) {
			throw new IllegalArgumentException("계좌번호 마지막 4자리가 필요합니다.");
		}

		LocalDateTime openedAt = Objects.requireNonNull(nowUtc, "계좌 개설 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		BankAccount account = openCustomerAccount(owner.getId(), bankCode, accountNumberCiphertext, accountNumberHmac,
			lastFour, openedAt);

		account.accountType = AccountType.INSURER_VERIFICATION;

		return account;
	}

	public static BankAccount openRewardPoolAccount(BankCustomer owner, String bankCode,
		String ciphertext, String hmac, String last4, LocalDateTime now) {
		BankAccount account = openInsurerVerificationAccount(owner, bankCode, ciphertext, hmac, last4, now);
		account.accountType = AccountType.REWARD_POOL;
		return account;
	}

	public static BankAccount openInsurerOperatingAccount(BankCustomer owner, String bankCode,
		String accountNumberCiphertext, String accountNumberHmac, String lastFour, LocalDateTime nowUtc) {
		BankAccount account = openInsurerVerificationAccount(owner, bankCode, accountNumberCiphertext,
			accountNumberHmac, lastFour, nowUtc);

		account.accountType = AccountType.INSURER_OPERATING;

		return account;
	}

	private void validateAmount(long amount) {
		if (amount <= 0) {
			throw new IllegalArgumentException("입출금 금액은 0보다 커야 합니다.");
		}
	}

	private void requireActive() {
		if (status != AccountStatus.ACTIVE) {
			throw new AccountBalanceException(Reason.ACCOUNT_INACTIVE);
		}
	}
}