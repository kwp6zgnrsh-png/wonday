package com.wonday.wonbankapi.customer.crypto;

import static org.assertj.core.api.Assertions.*;

import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.account.entity.BankCryptoKeyRegistry;
import com.wonday.wonbankapi.account.repository.BankCryptoKeyRegistryRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@DisplayName("고객 식별번호 HMAC 키 가드 및 V3 저장 제약 통합 테스트")
class CustomerIdentityHmacKeyGuardIntegrationTest {

	private static final String PURPOSE = "CUSTOMER_IDENTITY_HMAC";
	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_identity_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);
		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));
	}

	@Autowired private CustomerIdentityHmacKeyGuard guard;
	@Autowired private CustomerIdentityCrypto crypto;
	@Autowired private BankCustomerRepository customers;
	@Autowired private BankCryptoKeyRegistryRepository registry;
	@Autowired private PlatformTransactionManager transactionManager;
	@Autowired private Clock clock;

	@BeforeEach
	void clearTestDatabase() {
		customers.deleteAll();
		registry.deleteAll();
	}

	@Test
	@DisplayName("식별번호가 없는 기존 고객만 있으면 현재 키의 v1 검증값을 등록한다")
	void registersKeyForCustomersWithoutIdentity() {
		customers.saveAndFlush(customer("legacy1"));
		customers.saveAndFlush(customer("legacy2"));
		assertThat(customers.existsByIdentityHmacIsNotNull()).isFalse();
		guard.afterPropertiesSet();
		assertThat(registry.findByPurpose(PURPOSE).orElseThrow().getVerificationValue())
			.isEqualTo(TestFixtures.IDENTITY_KEY_VERIFICATION_V1);
		assertThat(customers.count()).isEqualTo(2L);
	}

	@Test
	@DisplayName("고정 v1 검증값을 가진 DB에서 같은 키의 가드 빈 초기화가 성공한다")
	void startsWithPersistedV1Verification() {
		registry.saveAndFlush(new BankCryptoKeyRegistry(PURPOSE, TestFixtures.IDENTITY_KEY_VERIFICATION_V1, nowUtc()));
		saveIdentifiedCustomer("existing");
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.registerBean(CustomerIdentityHmacKeyGuard.class, () -> new CustomerIdentityHmacKeyGuard(
				registry, customers, crypto, clock, transactionManager));
			assertThatCode(context::refresh).doesNotThrowAnyException();
		}
		assertThat(registry.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("다른 HMAC 키를 거부하고 원래 등록된 키 검증값을 유지한다")
	void rejectsDifferentKey() {
		guard.afterPropertiesSet();
		CustomerIdentityCrypto otherCrypto = new CustomerIdentityCrypto(TestFixtures.key(21), TestFixtures.key(23));
		CustomerIdentityHmacKeyGuard otherGuard = new CustomerIdentityHmacKeyGuard(
			registry, customers, otherCrypto, clock, transactionManager);
		assertThatThrownBy(otherGuard::afterPropertiesSet).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("현재 설정이 다릅니다");
		assertThat(registry.findByPurpose(PURPOSE).orElseThrow().getVerificationValue())
			.isEqualTo(TestFixtures.IDENTITY_KEY_VERIFICATION_V1);
	}

	@Test
	@DisplayName("기존 식별번호가 있는데 검증값이 없으면 자동 등록을 차단한다")
	void rejectsUnregisteredKeyWithExistingIdentity() {
		saveIdentifiedCustomer("existing");
		assertThatThrownBy(guard::afterPropertiesSet).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("기존 고객 식별번호가 있지만");
		assertThat(registry.findByPurpose(PURPOSE)).isEmpty();
		assertThat(customers.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("식별번호 키를 반복 확인해도 계좌번호 키를 덮어쓰거나 중복 등록하지 않는다")
	void keepsAccountKeySeparateAndRegistersOnce() {
		String accountVerification = "a".repeat(64);
		registry.saveAndFlush(new BankCryptoKeyRegistry("ACCOUNT_NUMBER_HMAC", accountVerification, nowUtc()));
		guard.afterPropertiesSet();
		guard.afterPropertiesSet();
		assertThat(registry.count()).isEqualTo(2L);
		assertThat(registry.findByPurpose("ACCOUNT_NUMBER_HMAC").orElseThrow().getVerificationValue())
			.isEqualTo(accountVerification);
	}

	@Test
	@DisplayName("같은 식별번호 HMAC은 DB UNIQUE 제약으로 다른 고객에게 저장할 수 없다")
	void databaseRejectsDuplicateIdentityHmac() {
		saveIdentifiedCustomer("firstuser");
		assertThatThrownBy(() -> saveIdentifiedCustomer("seconduser"))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(customers.count()).isEqualTo(1L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"ciphertext-only", "hmac-only", "missing-type", "empty-ciphertext", "invalid-hmac"})
	@DisplayName("식별번호 종류 암호문 HMAC의 불완전한 저장은 V3 CHECK 제약으로 거부한다")
	void databaseRejectsIncompleteIdentityStorage(String invalidCase) {
		BankCustomer customer = customer("invaliduser");
		// 엔티티 메서드를 우회하여 DB 자체의 제약을 검증한다.
		ReflectionTestUtils.setField(customer, "identityCiphertext", "v1:test-ciphertext");
		ReflectionTestUtils.setField(customer, "identityHmac", TestFixtures.IDENTITY_HMAC_V1);
		switch (invalidCase) {
			case "ciphertext-only" -> ReflectionTestUtils.setField(customer, "identityHmac", null);
			case "hmac-only" -> ReflectionTestUtils.setField(customer, "identityCiphertext", null);
			case "missing-type" -> ReflectionTestUtils.setField(customer, "identityType", null);
			case "empty-ciphertext" -> ReflectionTestUtils.setField(customer, "identityCiphertext", " ");
			case "invalid-hmac" -> ReflectionTestUtils.setField(customer, "identityHmac", "G".repeat(64));
			default -> throw new IllegalArgumentException("알 수 없는 테스트 입력");
		}
		assertThatThrownBy(() -> customers.saveAndFlush(customer)).isInstanceOfSatisfying(DataAccessException.class,
			error -> {
				assertThat(error.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
					sql -> assertThat(sql.getErrorCode()).isEqualTo(3819));
				assertThat(error).hasStackTraceContaining("ck_bank_customer_identity_storage");
			});
		assertThat(customers.count()).isZero();
	}

	private void saveIdentifiedCustomer(String loginId) {
		BankCustomer customer = customer(loginId);
		customer.registerIdentity(crypto.encrypt(customer.getCustomerRef(), customer.getIdentityType(),
			TestFixtures.IDENTITY_NUMBER), TestFixtures.IDENTITY_HMAC_V1, nowUtc());
		customers.saveAndFlush(customer);
	}

	private BankCustomer customer(String loginId) {
		return new BankCustomer(loginId, "test-password-hash", "식별번호 테스트 고객", null,
			NationalityType.DOMESTIC, nowUtc());
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}
