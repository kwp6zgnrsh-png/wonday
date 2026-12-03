package com.wonday.wonbankapi.account.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("보험사 인증 전용 계좌 생성")
class InsurerVerificationAccountTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final String BANK_CODE = "020";
	private static final String ACCOUNT_NUMBER = "1005123456789";
	private static final String LAST_FOUR = "6789";

	private BankCustomer owner;
	private String ciphertext;
	private String hmac;

	@BeforeEach
	void setUp() {
		owner = BankCustomer.createCorporateCustomer("insurer01", "test-only-password-hash", "테스트 보험사", "0212345678",
			TestFixtures.nowUtc());

		// DB에 저장된 고객 ID가 있는 상태를 재현한다.
		ReflectionTestUtils.setField(owner, "id", CUSTOMER_ID);

		AccountNumberCrypto crypto = TestFixtures.crypto();
		ciphertext = crypto.encrypt(BANK_CODE, ACCOUNT_NUMBER);
		hmac = crypto.fingerprint(BANK_CODE, ACCOUNT_NUMBER);
	}

	@Test
	@DisplayName("활성 법인의 인증 계좌는 잔액 0원과 원화·활성 상태로 생성된다")
	void createsVerificationAccount() {
		BankAccount account = BankAccount.openInsurerVerificationAccount(owner, BANK_CODE, ciphertext, hmac, LAST_FOUR,
			TestFixtures.nowUtc().plusNanos(789));

		assertThat(account.getId()).isNull();
		assertThat(account.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(account.getBankCode()).isEqualTo(BANK_CODE);
		assertThat(account.getLastFour()).isEqualTo(LAST_FOUR);
		assertThat(account.getAccountType()).isEqualTo(AccountType.INSURER_VERIFICATION);
		assertThat(account.getCurrency()).isEqualTo("KRW");
		assertThat(account.getBalance()).isZero();
		assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
		assertThat(account.getOpenedAt()).isEqualTo(TestFixtures.nowUtc());

		assertThat(UUID.fromString(account.getAccountRef()).toString()).isEqualTo(account.getAccountRef());

		assertThat(ReflectionTestUtils.getField(account, "accountNumberCiphertext")).isEqualTo(ciphertext);
		assertThat(ReflectionTestUtils.getField(account, "accountNumberHmac")).isEqualTo(hmac);
	}

	@Test
	@DisplayName("소유 고객이 없으면 계좌를 생성할 수 없다")
	void rejectsMissingOwner() {
		assertThatThrownBy(
			() -> BankAccount.openInsurerVerificationAccount(null, BANK_CODE, ciphertext, hmac, LAST_FOUR,
				TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("소유 고객의 저장 ID가 없거나 양수가 아니면 거부한다")
	void rejectsInvalidOwnerId(Long customerId) {
		ReflectionTestUtils.setField(owner, "id", customerId);

		assertThatThrownBy(this::openAccount).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"INDIVIDUAL", "SYSTEM"})
	@DisplayName("법인 이외의 고객은 인증 전용 계좌를 생성할 수 없다")
	void rejectsNonCorporateOwner(CustomerType type) {
		ReflectionTestUtils.setField(owner, "customerType", type);

		assertThatThrownBy(this::openAccount).isInstanceOf(IllegalStateException.class);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 법인은 인증 전용 계좌를 생성할 수 없다")
	void rejectsInactiveOwner(CustomerStatus status) {
		ReflectionTestUtils.setField(owner, "status", status);

		assertThatThrownBy(this::openAccount).isInstanceOf(IllegalStateException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"02", "0200", "ABC", " 020"})
	@DisplayName("은행 코드는 숫자 3자리여야 한다")
	void rejectsInvalidBankCode(String bankCode) {
		assertThatThrownBy(
			() -> BankAccount.openInsurerVerificationAccount(owner, bankCode, ciphertext, hmac, LAST_FOUR,
				TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@MethodSource("invalidCiphertexts")
	@DisplayName("계좌번호 암호문 누락·공백·저장 길이 초과를 거부한다")
	void rejectsInvalidCiphertext(String value) {
		assertThatThrownBy(() -> BankAccount.openInsurerVerificationAccount(owner, BANK_CODE, value, hmac, LAST_FOUR,
			TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	static Stream<String> invalidCiphertexts() {
		return Stream.of(null, "", " ", "a".repeat(513));
	}

	@ParameterizedTest
	@MethodSource("invalidHmacs")
	@DisplayName("계좌번호 HMAC은 소문자 16진수 64자리여야 한다")
	void rejectsInvalidHmac(String value) {
		assertThatThrownBy(
			() -> BankAccount.openInsurerVerificationAccount(owner, BANK_CODE, ciphertext, value, LAST_FOUR,
				TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	static Stream<String> invalidHmacs() {
		return Stream.of(null, "", "a".repeat(63), "a".repeat(65), "A".repeat(64), "g".repeat(64));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"123", "12345", "ABCD", " 123"})
	@DisplayName("계좌번호 마지막 자리는 정확히 숫자 4자리여야 한다")
	void rejectsInvalidLastFour(String lastFour) {
		assertThatThrownBy(
			() -> BankAccount.openInsurerVerificationAccount(owner, BANK_CODE, ciphertext, hmac, lastFour,
				TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("개설 시각이 없으면 거부한다")
	void rejectsMissingOpeningTime() {
		assertThatThrownBy(
			() -> BankAccount.openInsurerVerificationAccount(owner, BANK_CODE, ciphertext, hmac, LAST_FOUR,
				null)).isInstanceOf(NullPointerException.class);
	}

	private BankAccount openAccount() {
		LocalDateTime nowUtc = TestFixtures.nowUtc();

		return BankAccount.openInsurerVerificationAccount(owner, BANK_CODE, ciphertext, hmac, LAST_FOUR, nowUtc);
	}
}