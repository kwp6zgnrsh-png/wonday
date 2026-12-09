package com.wonday.wonbankapi.migration;

import static org.assertj.core.api.Assertions.*;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Base64;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Tag("integration")
@DisplayName("은행 스키마 마이그레이션 및 데이터 무결성 테스트")
class BankSchemaMigrationTest {

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_schema_test");

	private static final String ACCOUNT_ENCRYPTION_KEY = randomKey();
	private static final String ACCOUNT_HMAC_KEY = randomKey();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> ACCOUNT_ENCRYPTION_KEY);
		properties.add("wonbank.account.hmac-key", () -> ACCOUNT_HMAC_KEY);
		properties.add("wonbank.account.initialize-existing-key", () -> false);

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");
	}

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Flyway flyway;

	@Test
	@DisplayName("Flyway가 V16까지 적용하여 18개 테이블을 생성하고 재실행하지 않는다")
	void flywayCreatesEighteenTablesAndDoesNotReapplyMigrations() {
		assertThat(jdbc.queryForList("""
			select table_name
			from information_schema.tables
			where table_schema = database()
			  and table_name <> 'flyway_schema_history'
			""", String.class)).containsExactlyInAnyOrder("bank_customer", "bank_account", "external_member_link",
			"account_access_grant", "account_verification", "bank_transaction", "bank_entry", "idempotency_request",
			"outbox_event", "bank_crypto_key_registry", "one_won_verification", "bank_notification",
			"premium_payment_control", "claim_payout_control", "salary_payment_control", "honey_wallet", "honey_entry", "fx_quote");

		assertThat(flyway.info().current().getVersion().toString()).isEqualTo("16");

		flyway.validate();

		assertThat(flyway.migrate().migrationsExecuted).isZero();
	}

	@Test
	@Transactional
	@DisplayName("꿀머니는 음수 잔액과 중복 적립 및 없는 지갑의 이력을 거절한다")
	void honeyWalletAndEntriesEnforceIntegrity() {
		accounts();
		jdbc.update("insert into honey_wallet(customer_id, balance) values (1, 5000)");
		assertThatThrownBy(() -> jdbc.update("update honey_wallet set balance=-1 where customer_id=1"))
			.isInstanceOf(DataAccessException.class);
		String entrySql = """
			insert into honey_entry(entry_ref, customer_id, entry_type, business_ref,
			    amount_signed, balance_after, created_at)
			values (?, ?, ?, ?, ?, ?, '2026-12-08 00:00:00')
			""";
		jdbc.update(entrySql, ref(), 1, "REWARD", "reward:first-salary", 5000, 5000);
		assertThatThrownBy(() -> jdbc.update(entrySql, ref(), 1, "REWARD", "reward:first-salary", 5000, 5000))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(entrySql, ref(), 1, "PREMIUM_PAYMENT", "premium:6:1", 1000, 4000))
			.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update(entrySql, ref(), 2, "REWARD", "reward:first-salary", 1000, 1000))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(jdbc.queryForObject("select balance from honey_wallet where customer_id=1", Long.class))
			.isEqualTo(5000);
		assertThat(jdbc.queryForObject("select count(*) from honey_entry where customer_id=1", Integer.class))
			.isEqualTo(1);
	}

	@Test
	@Transactional
	@DisplayName("보험료 출금 제어는 회차 중복과 잘못된 금액·시도 번호·버전·시각을 거절한다")
	void premiumPaymentControlsEnforceBusinessKeyAndValidState() {
		jdbc.update("""
			insert into premium_payment_control (
			    contract_id,
			    installment_number,
			    external_member_id,
			    amount,
			    attempt_number,
			    created_at,
			    updated_at,
			    version
			)
			values (
			    123,
			    1,
			    '42',
			    10000,
			    1,
			    '2026-12-06 01:00:00',
			    '2026-12-06 01:00:00',
			    0
			)
			""");

		assertThatThrownBy(() -> jdbc.update("""
			insert into premium_payment_control (
			    contract_id,
			    installment_number,
			    external_member_id,
			    amount,
			    attempt_number,
			    created_at,
			    updated_at,
			    version
			)
			values (
			    123,
			    1,
			    '43',
			    20000,
			    1,
			    '2026-12-06 01:00:00',
			    '2026-12-06 01:00:00',
			    0
			)
			""")).isInstanceOf(DataIntegrityViolationException.class);

		assertCheck(() -> jdbc.update("""
			update premium_payment_control
			set amount = 0
			where contract_id = 123 and installment_number = 1
			"""), "ck_premium_payment_control_amount");

		assertCheck(() -> jdbc.update("""
			update premium_payment_control
			set attempt_number = 0
			where contract_id = 123 and installment_number = 1
			"""), "ck_premium_payment_control_attempt");

		assertCheck(() -> jdbc.update("""
			update premium_payment_control
			set version = -1
			where contract_id = 123 and installment_number = 1
			"""), "ck_premium_payment_control_version");

		assertCheck(() -> jdbc.update("""
			update premium_payment_control
			set updated_at = '2026-12-06 00:59:59'
			where contract_id = 123 and installment_number = 1
			"""), "ck_premium_payment_control_time");
	}

	@Test
	@Transactional
	@DisplayName("계좌 검색값 중복과 음수 잔액 및 잘못된 은행 코드를 거부한다")
	void accountNumbersAreUniqueAndBalancesCannotBeNegative() {
		accounts();

		assertCheck(() -> jdbc.update("update bank_account set balance = -1 where id = 101"), "ck_bank_account_amount");

		assertThatThrownBy(() -> jdbc.update("""
			update bank_account set account_number_hmac = ? where id = 102
			""", fingerprint(101))).isInstanceOf(DataIntegrityViolationException.class);

		assertCheck(() -> jdbc.update("update bank_account set bank_code = 'ABC' where id = 101"),
			"ck_bank_account_code");
	}

	@Test
	@Transactional
	@DisplayName("계좌 동의는 연결된 고객의 소유 계좌와 같은 서비스에만 등록할 수 있다")
	void grantsMustUseTheLinkedCustomersAccountAndService() {
		accounts();
		link(201, 1, "FARM");

		assertThatThrownBy(() -> grant(301, 201, 1, "FARM", 102)).isInstanceOf(DataIntegrityViolationException.class);

		assertThatThrownBy(() -> grant(302, 201, 1, "INSURANCE", 101)).isInstanceOf(
			DataIntegrityViolationException.class);

		grant(303, 201, 1, "FARM", 101);

		assertThatThrownBy(() -> grant(304, 201, 1, "FARM", 101)).isInstanceOf(DataIntegrityViolationException.class);

		jdbc.update("""
			update account_access_grant
			set revoked_at = '2026-12-01 01:00:00'
			where id = 303
			""");

		grant(305, 201, 1, "FARM", 101);
	}

	@Test
	@Transactional
	@DisplayName("철회한 회원 연결 이력을 보존하고 활성 연결 중복은 거부한다")
	void revokedExternalLinksKeepTheirHistoryButActiveOwnersAreUnique() {
		accounts();
		link(201, 1, "FARM");

		assertThatThrownBy(() -> link(202, 2, "FARM")).isInstanceOf(DataIntegrityViolationException.class);

		jdbc.update("""
			update external_member_link
			set revoked_at = '2026-12-01 01:00:00'
			where id = 201
			""");

		link(203, 2, "FARM");

		assertThat(jdbc.queryForObject("select count(*) from external_member_link", Integer.class)).isEqualTo(2);
	}

	@Test
	@Transactional
	@DisplayName("업무 거래와 요청 키의 중복을 각각 막고 응답 상태 정합성을 검사한다")
	void businessAndRequestKeysHaveSeparateDuplicateProtection() {
		accounts();
		transaction(401, "claim-123", 101, 102);

		assertThatThrownBy(() -> transaction(402, "claim-123", 101, 102)).isInstanceOf(
			DataIntegrityViolationException.class);

		request(501, "INSURANCE", "claim-request-1", 401L);

		assertThatThrownBy(() -> request(502, "INSURANCE", "claim-request-1", 401L)).isInstanceOf(
			DataIntegrityViolationException.class);

		request(503, "INSURANCE", "claim-request-2", 401L);

		assertThatThrownBy(() -> request(504, "FARM", "claim-request-3", 401L)).isInstanceOf(
			DataIntegrityViolationException.class);

		assertCheck(() -> jdbc.update("""
			update idempotency_request
			set status = 'COMPLETED'
			where id = 501
			"""), "ck_idempotency_state");

		jdbc.update("""
			update idempotency_request
			set status = 'COMPLETED',
			    response_status = 200,
			    response_payload = JSON_OBJECT('transactionRef', 'test'),
			    completed_at = '2026-12-01 01:00:00'
			where id = 501
			""");
	}

	@Test
	@Transactional
	@DisplayName("거래·원장의 잘못된 금액과 완료 상태를 거부하고 원장 합계를 확인한다")
	void transactionsAndEntriesRejectInvalidAmountsAndTerminalStates() {
		accounts();

		assertCheck(() -> transaction(401, "same-account", 101, 101), "ck_bank_transaction_amount");

		transaction(402, "claim-123", 101, 102);

		assertCheck(() -> jdbc.update("update bank_transaction set amount = 0 where id = 402"),
			"ck_bank_transaction_amount");

		assertCheck(() -> jdbc.update("""
			update bank_transaction
			set status = 'SUCCEEDED'
			where id = 402
			"""), "ck_bank_transaction_state");

		assertCheck(() -> entry(402, 1, 101, 0), "ck_bank_entry_amount");

		entry(402, 1, 101, -72000);
		entry(402, 2, 102, 72000);

		assertThatThrownBy(() -> entry(402, 2, 102, 72000)).isInstanceOf(DataIntegrityViolationException.class);

		assertThat(jdbc.queryForObject("""
			select sum(amount_signed)
			from bank_entry
			where transaction_id = 402
			""", Long.class)).isZero();

		jdbc.update("""
			update bank_transaction
			set status = 'SUCCEEDED',
			    completed_at = '2026-12-01 01:00:00'
			where id = 402
			""");
	}

	@Test
	@Transactional
	@DisplayName("계좌 확인 성공에는 동의와 일치하는 계좌가 필요하며 조회 장애를 구분한다")
	void verifiedAccountsRequireAnOwnerGrantAndFailuresRemainDistinct() {
		accounts();
		link(201, 1, "FARM");
		grant(301, 201, 1, "FARM", 101);
		request(501, "FARM", "verify-1", null);

		assertCheck(() -> jdbc.update("""
			insert into account_verification
			    (verification_ref, request_id, client_service, result, checked_at)
			values (?, 501, 'FARM', 'VERIFIED', '2026-12-01 00:00:00')
			""", ref()), "ck_account_verification_success");

		assertThatThrownBy(() -> jdbc.update("""
			insert into account_verification
			    (verification_ref, request_id, client_service,
			     grant_id, account_id, bank_code, result, checked_at)
			values (?, 501, 'FARM', 301, 101, '088',
			    'VERIFIED', '2026-12-01 00:00:00')
			""", ref())).isInstanceOf(DataIntegrityViolationException.class);

		jdbc.update("""
			insert into account_verification
			    (verification_ref, request_id, client_service,
			     grant_id, account_id, bank_code, result, checked_at)
			values (?, 501, 'FARM', 301, 101, '020',
			    'VERIFIED', '2026-12-01 00:00:00')
			""", ref());

		request(502, "FARM", "verify-2", null);

		jdbc.update("""
			insert into account_verification
			    (verification_ref, request_id, client_service,
			     result, failure_code, checked_at)
			values (?, 502, 'FARM', 'UNAVAILABLE',
			    'PROVIDER_UNAVAILABLE', '2026-12-01 00:00:00')
			""", ref());
	}

	@Test
	@Transactional
	@DisplayName("아웃박스는 실제 거래를 참조하고 발행 상태와 이벤트 중복을 검사한다")
	void outboxRequiresARealTransactionAndConsistentPublicationState() {
		accounts();
		transaction(401, "claim-123", 101, 102);

		jdbc.update("""
			insert into outbox_event
			    (event_ref, transaction_id, event_type,
			     payload, next_attempt_at, occurred_at)
			values (?, 401, 'TRANSACTION_SUCCEEDED',
			    JSON_OBJECT('transactionRef', 'test'),
			    '2026-12-01 00:00:00', '2026-12-01 00:00:00')
			""", ref());

		assertCheck(() -> jdbc.update("update outbox_event set status = 'PUBLISHED'"), "ck_outbox_state");

		assertCheck(() -> jdbc.update("update outbox_event set status = 'PROCESSING'"), "ck_outbox_state");

		jdbc.update("""
			update outbox_event
			set status = 'PROCESSING',
			    lock_token = ?,
			    locked_until = '2026-12-01 01:00:00'
			""", ref());

		jdbc.update("""
			update outbox_event
			set status = 'PUBLISHED',
			    published_at = '2026-12-01 01:00:00',
			    lock_token = null,
			    locked_until = null
			""");

		assertThatThrownBy(() -> jdbc.update("""
			insert into outbox_event
			    (event_ref, transaction_id, event_type,
			     payload, next_attempt_at, occurred_at)
			values (?, 401, 'TRANSACTION_SUCCEEDED', JSON_OBJECT(),
			    '2026-12-01 00:00:00', '2026-12-01 00:00:00')
			""", ref())).isInstanceOf(DataIntegrityViolationException.class);

		assertThatThrownBy(() -> jdbc.update("update outbox_event set transaction_id = 999999")).isInstanceOf(
			DataIntegrityViolationException.class);
	}

	private void accounts() {
		for (long id : new long[] {1, 2}) {
			jdbc.update("""
				insert into bank_customer
				    (id, customer_ref, login_id, password_hash,
				     customer_type, name, created_at, updated_at)
				values (?, ?, ?, 'test-only-password-hash',
				    'INDIVIDUAL', '가상 고객',
				    '2026-12-01 00:00:00', '2026-12-01 00:00:00')
				""", id, ref(), "test-" + id);
		}

		for (long id : new long[] {101, 102}) {
			jdbc.update("""
				insert into bank_account
				    (id, account_ref, customer_id, bank_code,
				     account_number_ciphertext, account_number_hmac,
				     last_four, opened_at)
				values (?, ?, ?, '020', 'test-only-ciphertext',
				    ?, '1234', '2026-12-01 00:00:00')
				""", id, ref(), id - 100, fingerprint(id));
		}
	}

	private void link(long id, long customer, String service) {
		jdbc.update("""
			insert into external_member_link
			    (id, customer_id, service_code, external_member_id, linked_at)
			values (?, ?, ?, 'external-123', '2026-12-01 00:00:00')
			""", id, customer, service);
	}

	private void grant(long id, long link, long customer, String service, long account) {
		jdbc.update("""
			insert into account_access_grant
			    (id, grant_ref, link_id, customer_id, service_code,
			     account_id, scope, consent_version, granted_at)
			values (?, ?, ?, ?, ?, ?, 'ACCOUNT_VERIFY',
			    'consent-v1', '2026-12-01 00:00:00')
			""", id, ref(), link, customer, service, account);
	}

	private void transaction(long id, String businessReference, long source, long destination) {
		jdbc.update("""
			insert into bank_transaction
			    (id, transaction_ref, client_service, transaction_type,
			     business_reference, source_account_id,
			     destination_account_id, amount, requested_at)
			values (?, ?, 'INSURANCE', 'CLAIM_PAYOUT',
			    ?, ?, ?, 72000, '2026-12-01 00:00:00')
			""", id, ref(), businessReference, source, destination);
	}

	private void request(long id, String service, String key, Long transaction) {
		jdbc.update("""
			insert into idempotency_request
			    (id, client_service, operation, request_key,
			     request_fingerprint, transaction_id, created_at)
			values (?, ?, 'TEST_OPERATION', ?, ?, ?, '2026-12-01 00:00:00')
			""", id, service, key, fingerprint(id), transaction);
	}

	private void entry(long transaction, int sequence, long account, long amount) {
		jdbc.update("""
			insert into bank_entry
			    (transaction_id, entry_no, account_id, amount_signed, recorded_at)
			values (?, ?, ?, ?, '2026-12-01 00:00:00')
			""", transaction, sequence, account, amount);
	}

	private static String ref() {
		return UUID.randomUUID().toString();
	}

	private static String fingerprint(long value) {
		return String.format("%064x", value);
	}

	private static String randomKey() {
		byte[] bytes = new byte[32];
		new SecureRandom().nextBytes(bytes);

		return Base64.getEncoder().encodeToString(bytes);
	}

	private static void assertCheck(Runnable statement, String constraint) {
		assertThatThrownBy(statement::run).isInstanceOf(DataAccessException.class).satisfies(error -> {
			Throwable cause = ((DataAccessException)error).getMostSpecificCause();

			assertThat(cause).isInstanceOf(SQLException.class);
			assertThat(((SQLException)cause).getErrorCode()).isEqualTo(3819);
			assertThat(cause.getMessage()).contains(constraint);
		});
	}
}
