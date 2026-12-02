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
import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;

public final class TestFixtures {

	public static final Clock CLOCK = Clock.fixed(
		Instant.parse("2026-12-01T15:00:00.123456789Z"), ZoneId.of("Asia/Seoul"));
	public static final String ACCOUNT_NUMBER = "1002123456789";
	// 실제 식별번호가 아닌 입력 형식 검증용 합성 값이다.
	public static final String IDENTITY_NUMBER = "0000000000000";
	// Python hmac.new(bytes([22]) * 32, message.encode(), hashlib.sha256).hexdigest()로 독립 계산한 v1 값이다.
	// 지문 message: "wonbank-customer-identity:v1:" + 식별번호 종류 + ":0000000000000"
	// 키 검증 message: "wonbank:key-check:customer-identity-hmac:v1"
	public static final String IDENTITY_HMAC_V1 = "a5c1d28d1baf01b75f3354f48e981d188a44956114a6fb98150aafb5a975e2d2";
	public static final String FOREIGN_IDENTITY_HMAC_V1 = "c41653c6ba901112687efc2ebaee0876785903f46ef8f307bf6542b3e9a017fd";
	public static final String IDENTITY_KEY_VERIFICATION_V1 = "7bcbd50f50d339e587526ffb8a9d96c9af0014ac6b45a321d2380e2357bc1f07";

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

	public static CustomerIdentityCrypto identityCrypto() {
		return new CustomerIdentityCrypto(key(21), key(22));
	}

	// 재현 가능한 단위 테스트 전용 키이며 실제 환경에서 사용하지 않는다.
	public static String key(int value) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, (byte)value);
		return Base64.getEncoder().encodeToString(bytes);
	}
}
