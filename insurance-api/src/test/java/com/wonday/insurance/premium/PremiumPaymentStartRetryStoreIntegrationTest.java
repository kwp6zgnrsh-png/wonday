package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.sql.PreparedStatement;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "insurance.premium.start-retry-seconds=300",
	"spring.rabbitmq.password=unused-test-password"})
@Import(PremiumPaymentStartRetryStoreIntegrationTest.FixedClockConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험료 신규 출금 재시도 예약 저장 MySQL 통합 테스트")
class PremiumPaymentStartRetryStoreIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String ERROR_CODE = "WONBANK_PREMIUM_ACCOUNT_REQUIRED";

	@Autowired
	private PremiumPaymentStartRetryStore store;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private long memberId;
	private long contractId;
	private long billId;

	@BeforeEach
	void setUp() {
		String suffix = UUID.randomUUID().toString();
		LocalDateTime accepted = NOW.minusDays(1);

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Retry Store Member',
			        'WORKER', 'DOMESTIC')
			""", "premium-retry-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Retry Store Product', 'Synthetic fixture', 'ACTIVE')
			""", "RETRY-" + suffix);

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
			""", productId, NOW.minusDays(2));

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		// 이번 테스트는 청구 생성이 아닌 재시도 예약 저장만 검증한다.
		billId = insert("""
			insert into premium_bill (
			    contract_id, installment_number,
			    amount, currency, due_at, status,
			    created_at, updated_at, version
			)
			values (?, 1, 11600, 'KRW', ?, 'READY', ?, ?, 0)
			""", contractId, accepted, accepted, accepted);

		insert("""
			insert into premium_auto_payment (
			    contract_id, enabled, enabled_at,
			    created_at, updated_at, version
			)
			values (?, true, ?, ?, ?, 0)
			""", contractId, accepted, accepted, accepted);
	}

	@Test
	@DisplayName("출금 전 실패는 READY 상태를 유지하고 300초 뒤 재시도를 저장한다")
	void savesRetryReservation() {
		assertThat(schedule()).isTrue();

		Map<String, Object> saved = row();

		assertThat(saved.get("status")).isEqualTo("READY");
		assertThat(saved.get("last_error_code")).isEqualTo(ERROR_CODE);
		assertThat(((Number)saved.get("version")).longValue()).isEqualTo(1L);

		assertThat(time("next_attempt_at")).isEqualTo(NOW.plusSeconds(300));
		assertThat(time("updated_at")).isEqualTo(NOW);

		assertThat(saved.get("external_member_id")).isNull();
		assertThat(saved.get("source_account_ref")).isNull();
		assertThat(saved.get("grant_ref")).isNull();
		assertThat(saved.get("requested_at")).isNull();
		assertThat(saved.get("lease_token")).isNull();
		assertThat(saved.get("lease_until")).isNull();
		assertThat(saved.get("transaction_ref")).isNull();
		assertThat(saved.get("completed_at")).isNull();
	}

	@Test
	@DisplayName("이미 예약된 청구는 시각과 사유 및 버전을 다시 변경하지 않는다")
	void doesNotExtendExistingReservation() {
		assertThat(schedule()).isTrue();

		Map<String, Object> before = row();

		assertThat(store.schedule(candidate(), "WONBANK_ACCOUNT_GRANT_EXPIRED")).isFalse();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("기존 예약 시각이 도래하면 새로운 재시도 예약을 저장한다")
	void reschedulesDueReservation() {
		jdbc.update("""
			update premium_bill
			set next_attempt_at = ?,
			    last_error_code = 'PREVIOUS_ERROR',
			    version = version + 1
			where id = ?
			""", NOW, billId);

		assertThat(schedule()).isTrue();

		assertThat(time("next_attempt_at")).isEqualTo(NOW.plusSeconds(300));
		assertThat(row().get("last_error_code")).isEqualTo(ERROR_CODE);
		assertThat(((Number)row().get("version")).longValue()).isEqualTo(2L);
	}

	@Test
	@DisplayName("자동출금 설정이 해제되면 신규 출금 재시도를 예약하지 않는다")
	void skipsDisabledSetting() {
		jdbc.update("""
			update premium_auto_payment
			set enabled = false,
			    disabled_at = ?,
			    updated_at = ?,
			    version = version + 1
			where contract_id = ?
			""", NOW, NOW, contractId);

		Map<String, Object> before = row();

		assertThat(schedule()).isFalse();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("자동출금 설정이 없으면 신규 출금 재시도를 예약하지 않는다")
	void skipsMissingSetting() {
		jdbc.update("""
			delete from premium_auto_payment
			where contract_id = ?
			""", contractId);

		Map<String, Object> before = row();

		assertThat(schedule()).isFalse();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("다른 작업자가 이미 출금을 시작했으면 요청과 선점을 변경하지 않는다")
	void preservesAlreadyStartedPayment() {
		String leaseToken = UUID.randomUUID().toString();

		jdbc.update("""
				update premium_bill
				set status = 'CONFIRMING',
				    external_member_id = ?,
				    source_account_ref = ?,
				    grant_ref = ?,
				    requested_at = ?,
				    lease_token = ?,
				    lease_until = ?,
				    version = version + 1
				where id = ?
				""", Long.toString(memberId), "22222222-2222-4222-8222-222222222222",
			"33333333-3333-4333-8333-333333333333", NOW, leaseToken, NOW.plusSeconds(60), billId);

		Map<String, Object> before = row();

		assertThat(schedule()).isFalse();

		assertThat(row()).isEqualTo(before);
		assertThat(row().get("lease_token")).isEqualTo(leaseToken);
		assertThat(row().get("status")).isEqualTo("CONFIRMING");
	}

	@Test
	@DisplayName("납부 예정일 이전의 청구는 재시도를 예약하지 않는다")
	void skipsFutureBill() {
		jdbc.update("""
			update premium_bill
			set due_at = ?
			where id = ?
			""", NOW.plusDays(1), billId);

		Map<String, Object> before = row();

		assertThat(schedule()).isFalse();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("계약 소유자가 다른 후보는 청구를 변경하지 않는다")
	void skipsWrongOwner() {
		Map<String, Object> before = row();

		assertThat(store.schedule(new PremiumPaymentCandidate(Long.MAX_VALUE, contractId, 1), ERROR_CODE)).isFalse();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("청구가 없는 회차는 재시도를 예약하지 않는다")
	void skipsMissingBill() {
		Map<String, Object> before = row();

		assertThat(store.schedule(new PremiumPaymentCandidate(memberId, contractId, 2), ERROR_CODE)).isFalse();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("바깥 트랜잭션이 롤백돼도 별도 트랜잭션의 재시도 예약은 유지된다")
	void commitsRetryIndependentlyOfOuterRollback() {
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		Boolean scheduled = transaction.execute(status -> {
			// 바깥 트랜잭션에서는 대상 행을 잠그지 않는다.
			boolean saved = schedule();

			status.setRollbackOnly();

			return saved;
		});

		assertThat(scheduled).isTrue();

		assertThat(row().get("last_error_code")).isEqualTo(ERROR_CODE);
		assertThat(time("next_attempt_at")).isEqualTo(NOW.plusSeconds(300));
		assertThat(((Number)row().get("version")).longValue()).isEqualTo(1L);
	}

	@Test
	@DisplayName("잘못된 사유 코드는 예약을 저장하지 않고 거절한다")
	void rejectsInvalidErrorCode() {
		Map<String, Object> before = row();

		assertThatThrownBy(() -> store.schedule(candidate(), "invalid-code")).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(row()).isEqualTo(before);
	}

	private boolean schedule() {
		return store.schedule(candidate(), ERROR_CODE);
	}

	private PremiumPaymentCandidate candidate() {
		return new PremiumPaymentCandidate(memberId, contractId, 1);
	}

	private Map<String, Object> row() {
		return jdbc.queryForMap("""
			select *
			from premium_bill
			where id = ?
			""", billId);
	}

	private LocalDateTime time(String column) {
		String sql = switch (column) {
			case "next_attempt_at" -> """
				select next_attempt_at
				from premium_bill
				where id = ?
				""";
			case "updated_at" -> """
				select updated_at
				from premium_bill
				where id = ?
				""";
			default -> throw new IllegalArgumentException("지원하지 않는 시각 컬럼입니다.");
		};

		return Objects.requireNonNull(jdbc.queryForObject(sql, LocalDateTime.class, billId));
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
		Clock premiumStartRetryClock() {
			return Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		}
	}
}