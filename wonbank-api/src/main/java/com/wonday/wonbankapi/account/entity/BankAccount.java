package com.wonday.wonbankapi.account.entity;

import java.time.LocalDateTime;
import java.util.UUID;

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
		CUSTOMER, INSURER_COLLECTION, INSURER_PAYOUT, REWARD_POOL, SYSTEM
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
}