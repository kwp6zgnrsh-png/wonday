package com.wonday.wonbankapi.account.crypto;

import static org.assertj.core.api.Assertions.*;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankCryptoKeyRegistry;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankCryptoKeyRegistryRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.AccountCryptoV1Vectors;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@DisplayName("계좌 HMAC 키 등록 및 검증 통합 테스트")
class AccountHmacKeyGuardIntegrationTest {

	private static final String KEY_PURPOSE = "ACCOUNT_NUMBER_HMAC";
	private static final String BANK_CODE = "020";
	private static final String ACCOUNT_NUMBER = "1002123456789";

	private static final String ENCRYPTION_KEY = randomKey();
	private static final String HMAC_KEY = randomKey();
	private static final String OTHER_HMAC_KEY = randomKey();

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_hmac_guard_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> ENCRYPTION_KEY);

		properties.add("wonbank.account.hmac-key", () -> HMAC_KEY);
		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
	}

	@Autowired
	private AccountHmacKeyGuard guard;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private BankCryptoKeyRegistryRepository keyRegistry;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private Clock clock;

	@BeforeEach
	void resetTestDatabase() {
		// 이 클래스 전용 테스트 컨테이너의 데이터만 정리한다.
		accounts.deleteAll();
		customers.deleteAll();
		keyRegistry.deleteAll();
	}

	@Test
	@DisplayName("계좌와 키 검증값이 없으면 현재 HMAC 키의 검증값을 최초 등록한다")
	void registersKeyWhenAccountsAndRegistryAreEmpty() {
		guard.afterPropertiesSet();

		BankCryptoKeyRegistry registration = keyRegistry.findByPurpose(KEY_PURPOSE).orElseThrow();

		assertThat(registration.getVerificationValue()).isEqualTo(crypto.hmacKeyVerificationValue());

		assertThat(keyRegistry.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("기존 v1 검증값과 계좌 HMAC을 저장한 DB에서는 같은 키의 가드 컨텍스트가 시작된다")
	void startsGuardContextWithPersistedV1Verification() {
		AccountNumberCrypto v1Crypto = createAccountWithPersistedV1Hmac();
		keyRegistry.saveAndFlush(new BankCryptoKeyRegistry(KEY_PURPOSE,
			AccountCryptoV1Vectors.KEY_VERIFICATION, nowUtc()));

		// 실제 빈 초기화 과정에서 afterPropertiesSet이 호출되는지 확인한다.
		try (AnnotationConfigApplicationContext startup = new AnnotationConfigApplicationContext()) {
			startup.registerBean(AccountHmacKeyGuard.class, () -> new AccountHmacKeyGuard(
				keyRegistry, accounts, v1Crypto, clock, transactionManager, false));
			assertThatCode(startup::refresh).doesNotThrowAnyException();
		}

		assertThat(keyRegistry.findByPurpose(KEY_PURPOSE).orElseThrow().getVerificationValue())
			.isEqualTo(AccountCryptoV1Vectors.KEY_VERIFICATION);
		assertThat(accounts.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("기존 v1 계좌 HMAC을 검증하여 독립 계산한 v1 키 검증값으로 최초 등록한다")
	void initializesFromPersistedV1AccountFingerprint() {
		AccountNumberCrypto v1Crypto = createAccountWithPersistedV1Hmac();
		assertThatCode(() -> initializer(v1Crypto).afterPropertiesSet()).doesNotThrowAnyException();
		assertThat(keyRegistry.findByPurpose(KEY_PURPOSE).orElseThrow().getVerificationValue())
			.isEqualTo(AccountCryptoV1Vectors.KEY_VERIFICATION);
		assertThat(accounts.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("기존 계좌가 있어도 등록된 HMAC 키와 같으면 검증을 통과한다")
	void acceptsSameKeyWhenAccountAlreadyExists() {
		guard.afterPropertiesSet();
		createAccount();

		assertThatCode(() -> guard.afterPropertiesSet()).doesNotThrowAnyException();

		assertThat(keyRegistry.count()).isEqualTo(1L);
		assertThat(accounts.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("다른 HMAC 키는 차단하고 기존 검증값과 계좌를 유지한다")
	void rejectsDifferentKeyWithoutChangingExistingRegistration() {
		guard.afterPropertiesSet();
		createAccount();

		String originalVerification = crypto.hmacKeyVerificationValue();

		AccountNumberCrypto otherCrypto = new AccountNumberCrypto(ENCRYPTION_KEY, OTHER_HMAC_KEY);

		// 같은 원문 번호라도 키가 다르면 검색값이 달라진다.
		assertThat(otherCrypto.fingerprint(BANK_CODE, ACCOUNT_NUMBER)).isNotEqualTo(
			crypto.fingerprint(BANK_CODE, ACCOUNT_NUMBER));

		AccountHmacKeyGuard otherGuard = new AccountHmacKeyGuard(keyRegistry, accounts, otherCrypto, clock,
			transactionManager, false);

		assertThatThrownBy(() -> otherGuard.afterPropertiesSet()).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("현재 설정이 다릅니다");

		BankCryptoKeyRegistry registration = keyRegistry.findByPurpose(KEY_PURPOSE).orElseThrow();

		assertThat(registration.getVerificationValue()).isEqualTo(originalVerification);

		assertThat(accounts.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("기존 계좌에 키 검증값이 없으면 기본 설정에서 자동 등록을 차단한다")
	void rejectsAutomaticRegistrationWhenLegacyAccountExists() {
		createAccount();

		assertThatThrownBy(() -> guard.afterPropertiesSet()).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("기존 계좌가 있지만");

		assertThat(keyRegistry.count()).isZero();
		assertThat(accounts.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("같은 용도로 검증값을 중복 등록하면 기존 값을 덮어쓰지 않는다")
	void duplicateRegistrationDoesNotOverwriteExistingValue() {
		guard.afterPropertiesSet();

		AccountNumberCrypto otherCrypto = new AccountNumberCrypto(ENCRYPTION_KEY, OTHER_HMAC_KEY);

		BankCryptoKeyRegistry duplicate = new BankCryptoKeyRegistry(KEY_PURPOSE, otherCrypto.hmacKeyVerificationValue(),
			nowUtc());

		assertThatThrownBy(() -> keyRegistry.saveAndFlush(duplicate)).isInstanceOf(
			DataIntegrityViolationException.class);

		BankCryptoKeyRegistry registration = keyRegistry.findByPurpose(KEY_PURPOSE).orElseThrow();

		assertThat(registration.getVerificationValue()).isEqualTo(crypto.hmacKeyVerificationValue());
	}

	@Test
	@DisplayName("초기 등록을 허용하고 기존 계좌의 키가 맞으면 검증값을 등록한다")
	void initializesExistingAccountsWhenKeysAreCorrect() {
		createAccount();

		AccountHmacKeyGuard initializer = initializer(crypto);

		assertThatCode(() -> initializer.afterPropertiesSet()).doesNotThrowAnyException();

		BankCryptoKeyRegistry registration = keyRegistry.findByPurpose(KEY_PURPOSE).orElseThrow();

		assertThat(registration.getVerificationValue()).isEqualTo(crypto.hmacKeyVerificationValue());

		assertThat(keyRegistry.count()).isEqualTo(1L);
		assertThat(accounts.count()).isEqualTo(1L);

		// 최초 등록 이후에는 초기 등록 옵션 없이도 시작할 수 있다.
		assertThatCode(() -> guard.afterPropertiesSet()).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("잘못된 HMAC 키로 기존 계좌를 초기 등록하면 거부하고 올바른 키의 재시도를 허용한다")
	void rejectsInitializationWhenHmacKeyIsWrong() {
		createAccount();

		AccountNumberCrypto wrongCrypto = new AccountNumberCrypto(ENCRYPTION_KEY, OTHER_HMAC_KEY);

		AccountHmacKeyGuard initializer = initializer(wrongCrypto);

		assertThatThrownBy(() -> initializer.afterPropertiesSet()).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("기존 계좌의 HMAC 검증에 실패");

		assertThat(keyRegistry.count()).isZero();
		assertThat(accounts.count()).isEqualTo(1L);

		// 실패 후 올바른 키로 다시 시도하면 등록할 수 있다.
		assertThatCode(() -> initializer(crypto).afterPropertiesSet()).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("잘못된 암호화 키로 기존 계좌를 초기 등록하면 복호화 실패로 거부한다")
	void rejectsInitializationWhenEncryptionKeyIsWrong() {
		createAccount();

		String wrongEncryptionKey = randomKey();

		AccountNumberCrypto wrongCrypto = new AccountNumberCrypto(wrongEncryptionKey, HMAC_KEY);

		AccountHmacKeyGuard initializer = initializer(wrongCrypto);

		assertThatThrownBy(() -> initializer.afterPropertiesSet()).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("복호화하지 못했습니다");

		assertThat(keyRegistry.count()).isZero();
		assertThat(accounts.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("초기 등록 옵션으로 이미 등록된 HMAC 키의 불일치를 우회할 수 없다")
	void initializationOptionDoesNotBypassRegisteredKeyMismatch() {
		guard.afterPropertiesSet();
		createAccount();

		String originalVerification = keyRegistry.findByPurpose(KEY_PURPOSE).orElseThrow().getVerificationValue();

		AccountNumberCrypto wrongCrypto = new AccountNumberCrypto(ENCRYPTION_KEY, OTHER_HMAC_KEY);

		// 초기 등록 옵션을 켜도 이미 등록된 키를 바꿀 수는 없다.
		AccountHmacKeyGuard initializer = initializer(wrongCrypto);

		assertThatThrownBy(() -> initializer.afterPropertiesSet()).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("현재 설정이 다릅니다");

		BankCryptoKeyRegistry registration = keyRegistry.findByPurpose(KEY_PURPOSE).orElseThrow();

		assertThat(registration.getVerificationValue()).isEqualTo(originalVerification);

		assertThat(keyRegistry.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("일부 기존 계좌만 HMAC이 일치하면 검증값을 등록하지 않는다")
	void rejectsInitializationWhenOnlySomeAccountsMatch() {
		createAccount();

		AccountNumberCrypto otherCrypto = new AccountNumberCrypto(ENCRYPTION_KEY, OTHER_HMAC_KEY);

		// 첫 번째 계좌와 다른 HMAC 키로 생성된 두 번째 계좌를 준비한다.
		createAccount("mixedtest", "1002987654321", otherCrypto);

		AccountHmacKeyGuard initializer = initializer(crypto);

		assertThatThrownBy(() -> initializer.afterPropertiesSet()).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("기존 계좌의 HMAC 검증에 실패");

		// 일부 계좌만 일치해도 검증값은 등록되면 안 된다.
		assertThat(keyRegistry.count()).isZero();
		assertThat(accounts.count()).isEqualTo(2L);
	}

	private void createAccount() {
		createAccount("guardtest", ACCOUNT_NUMBER, crypto);
	}

	private AccountNumberCrypto createAccountWithPersistedV1Hmac() {
		AccountNumberCrypto v1Crypto = new AccountNumberCrypto(
			AccountCryptoV1Vectors.ENCRYPTION_KEY, AccountCryptoV1Vectors.HMAC_KEY);
		BankCustomer customer = customers.saveAndFlush(new BankCustomer("v1customer", "test-password-hash",
			"기존 v1 고객", null, NationalityType.DOMESTIC, nowUtc()));
		// 저장된 HMAC은 현재 구현으로 만들지 않고 이전 v1 고정값을 사용한다.
		accounts.saveAndFlush(BankAccount.openCustomerAccount(customer.getId(), AccountCryptoV1Vectors.BANK_CODE,
			v1Crypto.encrypt(AccountCryptoV1Vectors.BANK_CODE, AccountCryptoV1Vectors.ACCOUNT_NUMBER),
			AccountCryptoV1Vectors.ACCOUNT_HMAC, "6789", nowUtc()));
		return v1Crypto;
	}

	private void createAccount(String loginId, String accountNumber, AccountNumberCrypto accountCrypto) {
		BankCustomer customer = new BankCustomer(loginId, "unused-test-password-hash", "가드 테스트 고객", null,
			NationalityType.DOMESTIC, nowUtc());

		BankCustomer savedCustomer = customers.saveAndFlush(customer);

		BankAccount account = BankAccount.openCustomerAccount(savedCustomer.getId(), BANK_CODE,
			accountCrypto.encrypt(BANK_CODE, accountNumber), accountCrypto.fingerprint(BANK_CODE, accountNumber),
			accountNumber.substring(accountNumber.length() - 4), nowUtc());

		accounts.saveAndFlush(account);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private static String randomKey() {
		byte[] bytes = new byte[32];
		new SecureRandom().nextBytes(bytes);

		return Base64.getEncoder().encodeToString(bytes);
	}

	private AccountHmacKeyGuard initializer(AccountNumberCrypto candidateCrypto) {
		return new AccountHmacKeyGuard(keyRegistry, accounts, candidateCrypto, clock, transactionManager, true);
	}
}
