package com.wonday.wonbankapi.support;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;

import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;

public final class TestFixtures {

	public static final Clock CLOCK = Clock.fixed(
		Instant.parse("2026-12-01T15:00:00.123456789Z"), ZoneId.of("Asia/Seoul"));
	public static final String ACCOUNT_NUMBER = "1002123456789";

	private TestFixtures() {
	}

	public static LocalDateTime nowUtc() {
		return LocalDateTime.now(CLOCK.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	public static BankCustomer customer(long id) {
		return customer(id, CustomerStatus.ACTIVE, CustomerType.INDIVIDUAL);
	}

	public static BankCustomer customer(long id, CustomerStatus status, CustomerType type) {
		BankCustomer customer = new BankCustomer("user" + id, "test-password-hash", "테스트 고객", "01012345678",
			NationalityType.DOMESTIC, nowUtc());
		ReflectionTestUtils.setField(customer, "id", id);
		ReflectionTestUtils.setField(customer, "status", status);
		ReflectionTestUtils.setField(customer, "customerType", type);
		return customer;
	}

	public static BankAccount account(long customerId) {
		AccountNumberCrypto crypto = crypto();
		return BankAccount.openCustomerAccount(customerId, "020", crypto.encrypt("020", ACCOUNT_NUMBER),
			crypto.fingerprint("020", ACCOUNT_NUMBER), "6789", nowUtc());
	}

	public static AccountNumberCrypto crypto() {
		return new AccountNumberCrypto(key(1), key(2));
	}

	// 재현 가능한 단위 테스트 전용 키이며 실제 환경에서 사용하지 않는다.
	public static String key(int value) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, (byte)value);
		return Base64.getEncoder().encodeToString(bytes);
	}
}
