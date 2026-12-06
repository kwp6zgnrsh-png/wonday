package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;

import com.wonday.insurance.banking.WonbankPremiumPaymentRequest;
import com.wonday.insurance.banking.WonbankPremiumPaymentResponse;
import com.wonday.insurance.banking.WonbankPremiumTransactionResponse;
import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@Import(PremiumPaymentResultStoreIntegrationTest.FixedClockConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험료 수납 결과 저장 MySQL 통합 테스트")
class PremiumPaymentResultStoreIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private String transactionRef;

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	private static final String FIRST_TOKEN = "66666666-6666-4666-8666-666666666666";

	private static final String SECOND_TOKEN = "77777777-7777-4777-8777-777777777777";

	private static final String OTHER_REF = "88888888-8888-4888-8888-888888888888";

	@Autowired
	private PremiumPaymentResultStore store;

	@Autowired
	private JdbcTemplate jdbc;

	private long memberId;
	private long contractId;
	private long billId;

	private Execute plan;

	@BeforeEach
	void setUp() {
		transactionRef = UUID.randomUUID().toString();
		String suffix = UUID.randomUUID().toString();
		LocalDateTime accepted = NOW.minusDays(1);

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Result Store Member',
			        'WORKER', 'DOMESTIC')
			""", "premium-result-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Result Store Product', 'Synthetic fixture', 'ACTIVE')
			""", "RESULT-" + suffix);

		// 이 테스트는 확정된 청구의 결과 저장만 검증하므로
		// 보험료 조건을 파싱하거나 새 청구를 생성하지 않는다.
		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			)
			values (?, 1, ?, 'Synthetic terms', '{}',
			        '[]', '{}', '{"coveragePeriod":"P1Y"}', '{}', '{}')
			""", productId, accepted);

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		billId = insert("""
				insert into premium_bill (
				    contract_id, installment_number, amount, currency,
				    due_at, status,
				    external_member_id, source_account_ref,
				    grant_ref, requested_at,
				    lease_token, lease_until,
				    created_at, updated_at
				)
				values (
				    ?, 1, 11600, 'KRW', ?, 'CONFIRMING',
				    ?, ?, ?, ?, ?, ?, ?, ?
				)
				""", contractId, accepted, Long.toString(memberId), ACCOUNT_REF, GRANT_REF, NOW, FIRST_TOKEN,
			NOW.plusSeconds(60), accepted, NOW);

		plan = plan(FIRST_TOKEN, false);
	}

	@Test
	@DisplayName("현재 선점자의 성공 결과를 PAID로 저장하고 선점을 해제한다")
	void completesPayment() {
		PremiumBillView result = store.complete(plan, payment());

		assertThat(result.status()).isEqualTo("PAID");
		assertThat(result.transactionRef()).isEqualTo(transactionRef);

		Map<String, Object> saved = row();

		assertThat(saved.get("status")).isEqualTo("PAID");
		assertThat(saved.get("transaction_ref")).isEqualTo(transactionRef);
		assertThat(saved.get("insurer_account_ref")).isEqualTo(INSURER_REF);
		assertThat(saved.get("lease_token")).isNull();
		assertThat(saved.get("lease_until")).isNull();
		assertThat(saved.get("next_attempt_at")).isNull();
		assertThat(saved.get("last_error_code")).isNull();
		assertThat(((Number)saved.get("version")).longValue()).isEqualTo(1L);

		assertOriginalSnapshot();
	}

	@Test
	@DisplayName("동일한 완료 응답을 반복 저장해도 기존 결과와 버전을 유지한다")
	void acceptsRepeatedCompletion() {
		store.complete(plan, payment());

		Map<String, Object> before = row();

		store.complete(plan, payment());

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("이미 완료된 청구에 다른 거래 결과를 덮어쓰지 않는다")
	void rejectsConflictingCompletion() {
		store.complete(plan, payment());
		Map<String, Object> before = row();

		WonbankPremiumPaymentResponse conflicting = new WonbankPremiumPaymentResponse(contractId, 1L, OTHER_REF,
			ACCOUNT_REF, INSURER_REF, 11_600L, "KRW", NOW.atOffset(ZoneOffset.UTC));

		assertBillingFailure(() -> store.complete(plan, conflicting), HttpStatus.CONFLICT,
			"PREMIUM_PAYMENT_RESULT_CONFLICT");

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("거래 조회로 확인한 성공 결과도 같은 방식으로 확정한다")
	void completesFromQuery() {
		WonbankPremiumTransactionResponse response = new WonbankPremiumTransactionResponse(transactionRef, "PREMIUM",
			"premium:" + contractId + ":1", ACCOUNT_REF, INSURER_REF, 11_600L, "KRW",
			WonbankPremiumTransactionResponse.Status.SUCCEEDED, null, NOW.atOffset(ZoneOffset.UTC),
			NOW.atOffset(ZoneOffset.UTC));

		assertThat(store.completeFromQuery(plan, response).status()).isEqualTo("PAID");

		assertThat(row().get("transaction_ref")).isEqualTo(transactionRef);
	}

	@Test
	@DisplayName("처리 중인 조회 결과를 성공으로 확정하지 않는다")
	void rejectsProcessingQueryResult() {
		Map<String, Object> before = row();

		WonbankPremiumTransactionResponse response = new WonbankPremiumTransactionResponse(transactionRef, "PREMIUM",
			"premium:" + contractId + ":1", ACCOUNT_REF, INSURER_REF, 11_600L, "KRW",
			WonbankPremiumTransactionResponse.Status.PROCESSING, null, NOW.atOffset(ZoneOffset.UTC), null);

		assertBillingFailure(() -> store.completeFromQuery(plan, response), HttpStatus.BAD_GATEWAY,
			"INVALID_PREMIUM_PAYMENT_RESPONSE");

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("청구의 시도 번호가 바뀌면 이전 시도의 완료와 재예약을 모두 거절한다")
	void rejectsResultsFromPreviousAttempt() {
		jdbc.update("""
			update premium_bill
			set payment_attempt_number = 2,
			    version = version + 1
			where id = ?
			""", billId);

		Map<String, Object> before = row();

		// 기존 plan은 시도 번호 1번이다.
		assertBillingFailure(() -> store.complete(plan, payment()), HttpStatus.CONFLICT,
			"PREMIUM_PAYMENT_CONTEXT_CHANGED");

		assertBillingFailure(() -> store.defer(plan, "WONBANK_TIMEOUT", 30L), HttpStatus.CONFLICT,
			"PREMIUM_PAYMENT_CONTEXT_CHANGED");

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("현재 시도 번호와 일치하는 성공 결과는 정상 저장한다")
	void completesCurrentAttempt() {
		jdbc.update("""
			update premium_bill
			set payment_attempt_number = 2,
			    version = version + 1
			where id = ?
			""", billId);

		Execute currentPlan = new Execute(memberId, billId, FIRST_TOKEN, false,
			new WonbankPremiumPaymentRequest(contractId, 1L, Long.toString(memberId), GRANT_REF, 11_600L, 2L),
			ACCOUNT_REF);

		PremiumBillView result = store.complete(currentPlan, payment());

		assertThat(result.status()).isEqualTo("PAID");
		assertThat(result.transactionRef()).isEqualTo(transactionRef);
		assertThat(((Number)row().get("payment_attempt_number")).longValue()).isEqualTo(2L);
	}

	@Test
	@DisplayName("선점 인계 후 이전 작업자의 완료와 재예약은 반영하지 않는다")
	void ignoresPreviousWorker() {
		jdbc.update("""
			update premium_bill
			set lease_token = ?,
			    lease_until = ?,
			    version = version + 1
			where id = ?
			""", SECOND_TOKEN, NOW.plusSeconds(120), billId);

		Map<String, Object> before = row();

		assertThat(store.complete(plan, payment()).status()).isEqualTo("CONFIRMING");

		store.defer(plan, "WONBANK_TIMEOUT", 30);

		assertThat(row()).isEqualTo(before);

		Execute currentPlan = plan(SECOND_TOKEN, true);

		assertThat(store.complete(currentPlan, payment()).status()).isEqualTo("PAID");
	}

	@Test
	@DisplayName("선점 만료 시각에 도착한 이전 작업자의 결과는 반영하지 않는다")
	void ignoresExpiredWorker() {
		jdbc.update("""
			update premium_bill
			set lease_until = ?
			where id = ?
			""", NOW, billId);

		Map<String, Object> before = row();

		assertThat(store.complete(plan, payment()).status()).isEqualTo("CONFIRMING");

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("재확인은 CONFIRMING을 유지하고 스냅샷을 보존한다")
	void schedulesConfirmation() {
		PremiumBillView result = store.defer(plan, "WONBANK_TIMEOUT", 30);

		assertThat(result.status()).isEqualTo("CONFIRMING");

		Map<String, Object> saved = row();

		assertThat(saved.get("last_error_code")).isEqualTo("WONBANK_TIMEOUT");
		assertThat(saved.get("lease_token")).isNull();
		assertThat(saved.get("lease_until")).isNull();

		assertThat(jdbc.queryForObject("""
			select next_attempt_at
			from premium_bill
			where id = ?
			""", LocalDateTime.class, billId)).isEqualTo(NOW.plusSeconds(30));

		assertOriginalSnapshot();
	}

	@Test
	@DisplayName("이미 납부 완료된 결과를 늦은 오류 응답이 되돌리지 않는다")
	void ignoresLateFailureAfterSuccess() {
		store.complete(plan, payment());
		Map<String, Object> before = row();

		assertThat(store.defer(plan, "WONBANK_TIMEOUT", 30).status()).isEqualTo("PAID");

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("요청 스냅샷이 달라졌으면 기존 실행 결과를 저장하지 않는다")
	void rejectsChangedSnapshot() {
		jdbc.update("""
			update premium_bill
			set grant_ref = ?
			where id = ?
			""", OTHER_REF, billId);

		Map<String, Object> before = row();

		assertBillingFailure(() -> store.complete(plan, payment()), HttpStatus.CONFLICT,
			"PREMIUM_PAYMENT_CONTEXT_CHANGED");

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("처리 중 회원 역할과 계약 상태가 바뀌어도 실제 수납 결과는 저장한다")
	void storesFinancialResultAfterRoleChange() {
		jdbc.update("update member set role = 'ADMIN' where id = ?", memberId);

		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", contractId);

		assertThat(store.complete(plan, payment()).status()).isEqualTo("PAID");
	}

	@Test
	@DisplayName("완료 UPDATE 실패 시 상태·거래·선점·버전을 모두 롤백한다")
	void rollsBackFailedCompletion() {
		Map<String, Object> before = row();

		String triggerName = "fail_premium_result_" + UUID.randomUUID().toString().replace("-", "");

		jdbc.execute("""
			CREATE TRIGGER `%s`
			BEFORE UPDATE ON premium_bill
			FOR EACH ROW
			BEGIN
			    IF NEW.id = %d AND NEW.status = 'PAID' THEN
			        SIGNAL SQLSTATE '45000'
			            SET MESSAGE_TEXT = 'synthetic result store failure';
			    END IF;
			END
			""".formatted(triggerName, billId));

		try {
			assertThatThrownBy(() -> store.complete(plan, payment())).rootCause()
				.isInstanceOfSatisfying(SQLException.class, exception -> {
					assertThat(exception.getSQLState()).isEqualTo("45000");
					assertThat(exception.getMessage()).contains("synthetic result store failure");
				});

			assertThat(row()).isEqualTo(before);
		} finally {
			jdbc.execute("DROP TRIGGER IF EXISTS `" + triggerName + "`");
		}

		assertThat(store.complete(plan, payment()).status()).isEqualTo("PAID");
	}

	private Execute plan(String token, boolean recovery) {
		return new Execute(memberId, billId, token, recovery,
			new WonbankPremiumPaymentRequest(contractId, 1L, Long.toString(memberId), GRANT_REF, 11_600L), ACCOUNT_REF);
	}

	private WonbankPremiumPaymentResponse payment() {
		return new WonbankPremiumPaymentResponse(contractId, 1L, transactionRef, ACCOUNT_REF, INSURER_REF, 11_600L,
			"KRW", NOW.atOffset(ZoneOffset.UTC));
	}

	private Map<String, Object> row() {
		return jdbc.queryForMap("select * from premium_bill where id = ?", billId);
	}

	private void assertOriginalSnapshot() {
		Map<String, Object> saved = row();

		assertThat(saved.get("external_member_id")).isEqualTo(Long.toString(memberId));
		assertThat(saved.get("source_account_ref")).isEqualTo(ACCOUNT_REF);
		assertThat(saved.get("grant_ref")).isEqualTo(GRANT_REF);

		assertThat(jdbc.queryForObject("""
			select requested_at
			from premium_bill
			where id = ?
			""", LocalDateTime.class, billId)).isEqualTo(NOW);
	}

	private void assertBillingFailure(Runnable action, HttpStatus expectedStatus, String expectedCode) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(PremiumBillingException.class, exception -> {
			assertThat(exception.getStatus()).isEqualTo(expectedStatus);
			assertThat(exception.getCode()).isEqualTo(expectedCode);
		});
	}

	private long insert(String sql, Object... values) {
		GeneratedKeyHolder holder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

			for (int index = 0; index < values.length; index++) {
				statement.setObject(index + 1, values[index]);
			}

			return statement;
		}, holder);

		return Objects.requireNonNull(holder.getKey()).longValue();
	}

	/* kwp6zgnrsh */
	@TestConfiguration(proxyBeanMethods = false)
	static class FixedClockConfiguration {

		@Bean
		@Primary
		Clock premiumResultStoreClock() {
			return Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		}
	}
}