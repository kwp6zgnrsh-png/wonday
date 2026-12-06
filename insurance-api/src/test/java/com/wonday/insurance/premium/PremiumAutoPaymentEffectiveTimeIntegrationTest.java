package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "insurance.premium.auto-payment-enabled=false",
	"insurance.premium.confirmation-enabled=false", "insurance.premium.payment-lease-seconds=60",
	"spring.rabbitmq.password=unused-test-password"})
@Import(PremiumAutoPaymentEffectiveTimeIntegrationTest.FixedClockConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
@DisplayName("보험료 자동출금 적용 시작 시각 MySQL 통합 테스트")
class PremiumAutoPaymentEffectiveTimeIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	@Autowired
	private PremiumPaymentCandidateReader reader;

	@Autowired
	private PremiumPaymentPreparationService preparation;

	@Autowired
	private PremiumAutoPaymentService autoPayments;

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
			values (?, 'unused-test-hash', 'Effective Time Member',
			        'WORKER', 'DOMESTIC')
			""", "auto-effective-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Effective Time Product', 'Synthetic fixture', 'ACTIVE')
			""", "AUTO-EFFECTIVE-" + suffix);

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

		// 기본 상태: 어제 자동출금을 설정했고 1분 전에 납기가 도래했다.
		for (int installment = 1; installment <= 12; installment++) {
			long insertedId = insert("""
					insert into premium_bill (
					    contract_id, installment_number,
					    amount, currency, due_at, status,
					    created_at, updated_at, version
					)
					values (?, ?, ?, 'KRW', ?, 'READY', ?, ?, 0)
					""", contractId, installment, installment == 12 ? 11_400L : 11_600L,
				installment == 1 ? NOW.minusMinutes(1) : NOW.plusMonths(installment - 1), accepted, accepted);

			if (installment == 1) {
				billId = insertedId;
			}
		}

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
			values (
			    ?, ?, 'PREMIUM_PAYMENT',
			    '22222222-2222-4222-8222-222222222222',
			    '33333333-3333-4333-8333-333333333333',
			    'v1', ?, ?
			)
			""", memberId, memberLinkId, accepted, accepted);
	}

	@Test
	@DisplayName("설정 이전에 납기가 지난 청구는 조회와 선점에서 모두 제외한다")
	void excludesBillsDueBeforeEnrollment() {
		changeEnabledAt(NOW);

		Map<String, Object> before = row();

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
		assertThat(preparation.prepareAutomatic(candidate())).isEmpty();

		assertThat(row()).isEqualTo(before);
		assertThat(row().get("status")).isEqualTo("READY");
	}

	@Test
	@DisplayName("설정 시각과 납기가 같으면 자동출금 대상으로 처리한다")
	void includesBillDueExactlyAtEnrollment() {
		changeEnabledAt(NOW);

		jdbc.update("""
			update premium_bill
			set due_at = ?
			where id = ?
			""", NOW, billId);

		assertThat(reader.findAutomaticPayments(20)).containsExactly(candidate());

		assertThat(preparation.prepareAutomatic(candidate())).isPresent();

		assertThat(row().get("status")).isEqualTo("CONFIRMING");
	}

	@Test
	@DisplayName("설정 이후 납기가 도래한 미납분은 설정을 유지하면 계속 처리할 수 있다")
	void keepsOverdueBillsWithinEnrollmentPeriodEligible() {
		assertThat(reader.findAutomaticPayments(20)).containsExactly(candidate());

		assertThat(preparation.prepareAutomatic(candidate())).isPresent();

		assertThat(row().get("status")).isEqualTo("CONFIRMING");
	}

	@Test
	@DisplayName("적용 대상 회차라도 납기가 아직 오지 않았으면 처리하지 않는다")
	void excludesFutureDueDate() {
		jdbc.update("""
			update premium_bill
			set due_at = ?
			where id = ?
			""", NOW.plusSeconds(1), billId);

		Map<String, Object> before = row();

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
		assertThat(preparation.prepareAutomatic(candidate())).isEmpty();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("후보 조회 후 해제하고 다시 설정하면 새 설정 시각으로 선점을 재검증한다")
	void rechecksEnrollmentTimeAfterReenabling() {
		assertThat(reader.findAutomaticPayments(20)).containsExactly(candidate());

		PremiumPaymentCandidate selected = candidate();

		autoPayments.disable(memberId, contractId);
		autoPayments.enable(memberId, contractId);

		Map<String, Object> before = row();

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
		assertThat(preparation.prepareAutomatic(selected)).isEmpty();

		assertThat(row()).isEqualTo(before);

		assertThat(jdbc.queryForObject("""
			select enabled_at
			from premium_auto_payment
			where contract_id = ?
			""", LocalDateTime.class, contractId)).isEqualTo(NOW);
	}

	@Test
	@DisplayName("이미 켜진 자동출금을 다시 켜도 기존 적용 시작 시각을 유지한다")
	void repeatedEnablePreservesOriginalEnrollmentTime() {
		LocalDateTime before = jdbc.queryForObject("""
			select enabled_at
			from premium_auto_payment
			where contract_id = ?
			""", LocalDateTime.class, contractId);

		autoPayments.enable(memberId, contractId);

		assertThat(jdbc.queryForObject("""
			select enabled_at
			from premium_auto_payment
			where contract_id = ?
			""", LocalDateTime.class, contractId)).isEqualTo(before);

		assertThat(reader.findAutomaticPayments(20)).containsExactly(candidate());
	}

	@Test
	@DisplayName("새 설정 시각 이전 미납분도 사용자가 직접 납부할 수 있다")
	void allowsManualPaymentForExcludedBill() {
		changeEnabledAt(NOW);

		assertThat(reader.findAutomaticPayments(20)).isEmpty();

		PremiumPaymentPlan plan = preparation.prepare(memberId, contractId, 1);

		assertThat(plan).isInstanceOfSatisfying(Execute.class, execution -> assertThat(execution.recovery()).isFalse());

		assertThat(row().get("status")).isEqualTo("CONFIRMING");
	}

	@Test
	@DisplayName("기존 거래 확인은 자동출금 재설정 시각과 관계없이 원래 요청을 유지한다")
	void confirmsExistingRequestAfterReenabling() {
		PremiumPaymentPlan firstPlan = preparation.prepareAutomatic(candidate()).orElseThrow();

		assertThat(firstPlan).isInstanceOf(Execute.class);

		Execute first = (Execute)firstPlan;

		autoPayments.disable(memberId, contractId);
		autoPayments.enable(memberId, contractId);

		jdbc.update("""
			update premium_bill
			set lease_until = ?,
			    version = version + 1
			where id = ?
			""", NOW, billId);

		assertThat(reader.findConfirmations(20)).containsExactly(candidate());

		PremiumPaymentPlan recoveredPlan = preparation.prepareConfirmation(candidate()).orElseThrow();

		assertThat(recoveredPlan).isInstanceOfSatisfying(Execute.class, recovered -> {
			assertThat(recovered.recovery()).isTrue();
			assertThat(recovered.request()).isEqualTo(first.request());
			assertThat(recovered.sourceAccountRef()).isEqualTo(first.sourceAccountRef());
			assertThat(recovered.leaseToken()).isNotEqualTo(first.leaseToken());
		});
	}

	@ParameterizedTest
	@CsvSource({"1, true", "0, false", "-1, false"})
	@DisplayName("보장 종료 직전에는 자동출금이 가능하고 종료 시각부터는 조회·선점·활성화를 차단한다")
	void appliesSameCoverageBoundary(long remainingMicros, boolean allowed) {
		LocalDateTime coverageTo = NOW.plusNanos(remainingMicros * 1000L);

		jdbc.update("""
			update insurance_contract
			set coverage_to = ?
			where id = ?
			""", coverageTo, contractId);

		if (allowed) {
			assertThat(reader.findAutomaticPayments(20)).containsExactly(candidate());

			autoPayments.enable(memberId, contractId);

			assertThat(preparation.prepareAutomatic(candidate())).isPresent();
		} else {
			Map<String, Object> before = row();

			assertThat(reader.findAutomaticPayments(20)).isEmpty();
			assertThat(preparation.prepareAutomatic(candidate())).isEmpty();

			assertThatThrownBy(() -> autoPayments.enable(memberId, contractId)).isInstanceOfSatisfying(
				PremiumBillingException.class,
				exception -> assertThat(exception.getCode()).isEqualTo("PREMIUM_AUTO_PAYMENT_NOT_ALLOWED"));

			assertThat(row()).isEqualTo(before);
		}
	}

	@Test
	@DisplayName("만기 전에 시작한 거래는 종료 시각 이후에도 기존 요청으로 확인한다")
	void confirmsPaymentStartedBeforeCoverageEnded() {
		PremiumPaymentPlan firstPlan = preparation.prepareAutomatic(candidate()).orElseThrow();

		assertThat(firstPlan).isInstanceOf(Execute.class);

		Execute first = (Execute)firstPlan;

		// 신규 출금은 만기 전에 시작했고, 이후 만기와 선점 만료가 도래한 상태.
		jdbc.update("""
			update insurance_contract
			set coverage_to = ?
			where id = ?
			""", NOW, contractId);

		jdbc.update("""
			update premium_bill
			set lease_until = ?,
			    version = version + 1
			where id = ?
			""", NOW, billId);

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
		assertThat(reader.findConfirmations(20)).containsExactly(candidate());

		PremiumPaymentPlan recovered = preparation.prepareConfirmation(candidate()).orElseThrow();

		assertThat(recovered).isInstanceOfSatisfying(Execute.class, execution -> {
			assertThat(execution.recovery()).isTrue();
			assertThat(execution.request()).isEqualTo(first.request());
			assertThat(execution.leaseToken()).isNotEqualTo(first.leaseToken());
		});
	}

	private void changeEnabledAt(LocalDateTime enabledAt) {
		jdbc.update("""
			update premium_auto_payment
			set enabled_at = ?,
			    updated_at = ?,
			    version = version + 1
			where contract_id = ?
			""", enabledAt, NOW, contractId);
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
		Clock premiumEffectiveTimeClock() {
			return Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		}
	}
}