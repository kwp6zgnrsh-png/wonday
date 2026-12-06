package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "insurance.premium.auto-payment-enabled=false",
	"insurance.premium.confirmation-enabled=false", "spring.rabbitmq.password=unused-test-password"})
@Import(PremiumPaymentCandidateReaderIntegrationTest.FixedClockConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
@DisplayName("보험료 처리 후보 조회 MySQL 통합 테스트")
class PremiumPaymentCandidateReaderIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	@Autowired
	private PremiumPaymentCandidateReader reader;

	@Autowired
	private JdbcTemplate jdbc;

	private long versionId;

	@BeforeEach
	void setUp() {
		String suffix = UUID.randomUUID().toString();

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Candidate Product', 'Synthetic fixture', 'ACTIVE')
			""", "CANDIDATE-" + suffix);

		versionId = insert("""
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
	}

	@Test
	@DisplayName("자동출금이 켜진 활성 계약의 납기 도래 READY 청구를 조회한다")
	void selectsDueAutomaticPayment() {
		Fixture fixture = ready(NOW, true);

		assertThat(reader.findAutomaticPayments(20)).containsExactly(fixture.candidate());

		assertThat(reader.findConfirmations(20)).isEmpty();
	}

	@Test
	@DisplayName("자동출금 설정이 없거나 꺼져 있으면 신규 출금 후보에서 제외한다")
	void excludesMissingOrDisabledSetting() {
		ready(NOW.minusDays(1), null);
		ready(NOW.minusDays(1), false);

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
	}

	@Test
	@DisplayName("납부 예정일 이전의 청구는 신규 출금 후보에서 제외한다")
	void excludesFutureBill() {
		ready(NOW.plusSeconds(1), true);

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
	}

	@Test
	@DisplayName("종료된 계약과 약관 미동의 계약은 신규 출금 후보에서 제외한다")
	void excludesInactiveOrUnacceptedContract() {
		Fixture terminated = ready(NOW, true);
		Fixture unaccepted = ready(NOW, true);

		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", terminated.contractId());

		jdbc.update("""
			update insurance_contract
			set terms_accepted = false
			where id = ?
			""", unaccepted.contractId());

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
	}

	@Test
	@DisplayName("처리 중이거나 취소된 청구는 신규 출금 후보에서 제외한다")
	void excludesNonReadyBills() {
		Fixture confirming = ready(NOW, true);
		Fixture cancelled = ready(NOW, true);

		confirming(confirming, null, null);

		jdbc.update("""
			update premium_bill
			set status = 'CANCELLED'
			where id = ?
			""", cancelled.billId());

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({"-1, true", "0, true", "1, false"})
	@DisplayName("신규 출금은 재시도 예정 시각이 도래한 경우에만 조회한다")
	void respectsAutomaticPaymentRetryTime(long seconds, boolean expected) {
		Fixture fixture = ready(NOW.minusDays(1), true);

		jdbc.update("""
			update premium_bill
			set next_attempt_at = ?
			where id = ?
			""", NOW.plusSeconds(seconds), fixture.billId());

		if (expected) {
			assertThat(reader.findAutomaticPayments(20)).containsExactly(fixture.candidate());
		} else {
			assertThat(reader.findAutomaticPayments(20)).isEmpty();
		}
	}

	@Test
	@DisplayName("자동출금 해제와 계약 종료 및 역할 변경 후에도 기존 거래 확인 후보를 조회한다")
	void confirmsRegardlessOfCurrentSettingsAndRole() {
		Fixture fixture = ready(NOW.minusDays(1), false);

		confirming(fixture, null, null);

		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", fixture.contractId());

		jdbc.update("""
			update member
			set role = 'ADMIN'
			where id = ?
			""", fixture.memberId());

		assertThat(reader.findConfirmations(20)).containsExactly(fixture.candidate());

		assertThat(reader.findAutomaticPayments(20)).isEmpty();
	}

	@Test
	@DisplayName("자동출금 설정이 없는 직접 납부 거래도 결과 확인 후보에 포함한다")
	void confirmsManualPaymentWithoutAutomaticSetting() {
		Fixture fixture = ready(NOW.minusDays(1), null);

		confirming(fixture, null, null);

		assertThat(reader.findConfirmations(20)).containsExactly(fixture.candidate());
	}

	@ParameterizedTest
	@CsvSource(nullValues = "NULL", value = {"NULL, NULL, true", "0, 0, true", "-1, -1, true", "1, NULL, false",
		"NULL, 1, false", "-1, 1, false", "1, -1, false"})
	@DisplayName("거래 확인은 재시도 시각과 선점 만료 시각이 모두 도래해야 조회한다")
	void respectsConfirmationRetryAndLease(Integer retrySeconds, Integer leaseSeconds, boolean expected) {
		Fixture fixture = ready(NOW.minusDays(1), null);

		LocalDateTime retryAt = retrySeconds == null ? null : NOW.plusSeconds(retrySeconds);

		LocalDateTime leaseUntil = leaseSeconds == null ? null : NOW.plusSeconds(leaseSeconds);

		confirming(fixture, retryAt, leaseUntil);

		if (expected) {
			assertThat(reader.findConfirmations(20)).containsExactly(fixture.candidate());
		} else {
			assertThat(reader.findConfirmations(20)).isEmpty();
		}
	}

	@Test
	@DisplayName("신규 출금 후보는 작은 ID보다 실제 재시도 예정 시각을 우선한다")
	void ordersAutomaticPaymentsByEligibleTime() {
		Fixture olderId = ready(NOW.minusDays(1), true);
		Fixture newerId = ready(NOW.minusMinutes(30), true);

		jdbc.update("""
			update premium_bill
			set next_attempt_at = ?
			where id = ?
			""", NOW, olderId.billId());

		assertThat(reader.findAutomaticPayments(20)).containsExactly(newerId.candidate(), olderId.candidate());

		assertThat(reader.findAutomaticPayments(1)).containsExactly(newerId.candidate());
	}

	@Test
	@DisplayName("거래 확인 후보도 작은 ID보다 실제 재시도 예정 시각을 우선한다")
	void ordersConfirmationsByEligibleTime() {
		Fixture olderId = ready(NOW.minusDays(1), null);
		Fixture newerId = ready(NOW.minusDays(1), null);

		confirming(olderId, NOW, null);
		confirming(newerId, NOW.minusMinutes(1), null);

		assertThat(reader.findConfirmations(20)).containsExactly(newerId.candidate(), olderId.candidate());

		assertThat(reader.findConfirmations(1)).containsExactly(newerId.candidate());
	}

	@Test
	@DisplayName("처리 가능 시각이 같으면 청구 ID 순서로 조회하고 개수 제한을 지킨다")
	void ordersTiesByBillId() {
		Fixture first = ready(NOW, true);
		Fixture second = ready(NOW, true);
		Fixture third = ready(NOW, true);

		assertThat(reader.findAutomaticPayments(2)).containsExactly(first.candidate(), second.candidate());

		assertThat(reader.findAutomaticPayments(20)).containsExactly(first.candidate(), second.candidate(),
			third.candidate());
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1, 1001})
	@DisplayName("허용 범위를 벗어난 조회 개수는 두 경로 모두 거절한다")
	void rejectsInvalidLimit(int limit) {
		assertThatThrownBy(() -> reader.findAutomaticPayments(limit)).isInstanceOf(IllegalArgumentException.class);

		assertThatThrownBy(() -> reader.findConfirmations(limit)).isInstanceOf(IllegalArgumentException.class);
	}

	private Fixture ready(LocalDateTime dueAt, Boolean enabled) {
		String suffix = UUID.randomUUID().toString();
		LocalDateTime accepted = NOW.minusDays(1);

		long memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Candidate Member',
			        'WORKER', 'DOMESTIC')
			""", "candidate-" + suffix);

		long contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		long billId = insert("""
			insert into premium_bill (
			    contract_id, installment_number,
			    amount, currency, due_at, status,
			    created_at, updated_at, version
			)
			values (?, 1, 11600, 'KRW', ?, 'READY', ?, ?, 0)
			""", contractId, dueAt, accepted, accepted);

		if (enabled != null) {
			insert("""
				insert into premium_auto_payment (
				    contract_id, enabled, enabled_at,
				    created_at, updated_at, version
				)
				values (?, ?, ?, ?, ?, 0)
				""", contractId, enabled, enabled ? accepted : null, accepted, accepted);
		}

		return new Fixture(memberId, contractId, billId);
	}

	private void confirming(Fixture fixture, LocalDateTime nextAttemptAt, LocalDateTime leaseUntil) {
		String leaseToken = leaseUntil == null ? null : UUID.randomUUID().toString();

		jdbc.update("""
				update premium_bill
				set status = 'CONFIRMING',
				    external_member_id = ?,
				    source_account_ref = ?,
				    grant_ref = ?,
				    requested_at = ?,
				    next_attempt_at = ?,
				    lease_token = ?,
				    lease_until = ?
				where id = ?
				""", Long.toString(fixture.memberId()), "22222222-2222-4222-8222-222222222222",
			"33333333-3333-4333-8333-333333333333", NOW.minusMinutes(5), nextAttemptAt, leaseToken, leaseUntil,
			fixture.billId());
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
	private record Fixture(long memberId, long contractId, long billId) {

		PremiumPaymentCandidate candidate() {
			return new PremiumPaymentCandidate(memberId, contractId, 1);
		}
	}

	/* kwp6zgnrsh */
	@TestConfiguration(proxyBeanMethods = false)
	static class FixedClockConfiguration {

		@Bean
		@Primary
		Clock premiumCandidateReaderClock() {
			return Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		}
	}
}