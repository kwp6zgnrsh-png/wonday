package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

import com.wonday.insurance.banklink.WonbankAccountLinkException;
import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;
import com.wonday.insurance.premium.PremiumPaymentPlan.Waiting;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "insurance.premium.auto-payment-enabled=false",
	"insurance.premium.confirmation-enabled=false", "insurance.premium.payment-lease-seconds=60",
	"spring.rabbitmq.password=unused-test-password"})
@Import(PremiumManualPaymentRetryIntegrationTest.FixedClockConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험료 직접 납부 재시도 대기 구분 MySQL 통합 테스트")
class PremiumManualPaymentRetryIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	@Autowired
	private PremiumPaymentPreparationService preparation;

	@Autowired
	private JdbcTemplate jdbc;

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
			values (?, 'unused-test-hash', 'Manual Retry Member',
			        'WORKER', 'DOMESTIC')
			""", "manual-retry-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Manual Retry Product', 'Synthetic fixture', 'ACTIVE')
			""", "MANUAL-RETRY-" + suffix);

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

		// 이미 금액이 확정된 청구의 납부 준비를 검증한다.
		billId = insert("""
			insert into premium_bill (
			    contract_id, installment_number,
			    amount, currency, due_at, status,
			    next_attempt_at, last_error_code,
			    created_at, updated_at, version
			)
			values (?, 1, 11600, 'KRW', ?, 'READY',
			        ?, 'WONBANK_PREMIUM_ACCOUNT_REQUIRED',
			        ?, ?, 0)
			""", contractId, accepted, NOW.plusMinutes(5), accepted, accepted);

		insert("""
			insert into premium_auto_payment (
			    contract_id, enabled, enabled_at,
			    created_at, updated_at, version
			)
			values (?, true, ?, ?, ?, 0)
			""", contractId, accepted, accepted, accepted);

		long memberLinkId = insert("""
			insert into wonbank_member_link (
			    member_id, wonbank_link_id, wonbank_customer_ref,
			    linked_at, last_verified_at
			)
			values (?, ?, '11111111-1111-4111-8111-111111111111', ?, ?)
			""", memberId, memberId, accepted, accepted);

		insert("""
			insert into wonbank_account_link (
			    member_id, member_link_id, purpose,
			    account_ref, grant_ref, consent_version,
			    linked_at, verified_at
			)
			values (?, ?, 'PREMIUM_PAYMENT', ?, ?, 'v1', ?, ?)
			""", memberId, memberLinkId, ACCOUNT_REF, GRANT_REF, accepted, accepted);
	}

	@Test
	@DisplayName("직접 납부는 신규 자동출금 대기 시간을 해제하고 즉시 선점한다")
	void manualPaymentBypassesStartRetryDelay() {
		PremiumPaymentPlan plan = preparation.prepare(memberId, contractId, 1);

		assertThat(plan).isInstanceOfSatisfying(Execute.class, execution -> {
			assertThat(execution.recovery()).isFalse();
			assertThat(execution.sourceAccountRef()).isEqualTo(ACCOUNT_REF);
			assertThat(execution.request().grantRef()).isEqualTo(GRANT_REF);
			assertThat(execution.request().amount()).isEqualTo(11_600L);

			assertThat(row().get("lease_token")).isEqualTo(execution.leaseToken());
		});

		Map<String, Object> saved = row();

		assertThat(saved.get("status")).isEqualTo("CONFIRMING");
		assertThat(saved.get("next_attempt_at")).isNull();
		assertThat(saved.get("last_error_code")).isNull();

		assertThat(jdbc.queryForObject("""
			select requested_at
			from premium_bill
			where id = ?
			""", LocalDateTime.class, billId)).isEqualTo(NOW);
	}

	@Test
	@DisplayName("자동출금은 신규 출금 재시도 예정 시각 전에는 선점하지 않는다")
	void automaticPaymentKeepsStartRetryDelay() {
		Map<String, Object> before = row();

		assertThat(preparation.prepareAutomatic(candidate())).isEmpty();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("직접 납부 준비가 계좌 오류로 실패하면 기존 재시도 예약을 유지한다")
	void preservesReservationWhenAccountValidationFails() {
		jdbc.update("""
			delete from wonbank_account_link
			where member_id = ?
			""", memberId);

		Map<String, Object> before = row();

		assertThatThrownBy(() -> preparation.prepare(memberId, contractId, 1)).isInstanceOf(
			WonbankAccountLinkException.class);

		assertThat(row()).isEqualTo(before);
		assertThat(row().get("status")).isEqualTo("READY");
	}

	@Test
	@DisplayName("직접 납부 재요청도 이미 진행 중인 거래의 유효한 선점을 해제하지 않는다")
	void manualPaymentPreservesActiveLease() {
		preparation.prepare(memberId, contractId, 1);

		Map<String, Object> before = row();

		PremiumPaymentPlan repeated = preparation.prepare(memberId, contractId, 1);

		assertThat(repeated).isInstanceOf(Waiting.class);
		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("직접 납부 재요청도 CONFIRMING의 결과 재확인 대기 시간을 해제하지 않는다")
	void manualPaymentPreservesConfirmationRetryDelay() {
		preparation.prepare(memberId, contractId, 1);

		jdbc.update("""
			update premium_bill
			set lease_token = null,
			    lease_until = null,
			    next_attempt_at = ?,
			    last_error_code = 'WONBANK_TIMEOUT',
			    version = version + 1
			where id = ?
			""", NOW.plusSeconds(30), billId);

		Map<String, Object> before = row();

		PremiumPaymentPlan repeated = preparation.prepare(memberId, contractId, 1);

		assertThat(repeated).isInstanceOf(Waiting.class);
		assertThat(row()).isEqualTo(before);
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
		Clock premiumManualRetryClock() {
			return Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		}
	}
}