package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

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

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "insurance.premium.payment-lease-seconds=60",
	"spring.rabbitmq.password=unused-test-password"})
@Import(PremiumPaymentBackgroundPreparationIntegrationTest.FixedClockConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험료 자동출금 및 결과 확인 선점 MySQL 통합 테스트")
class PremiumPaymentBackgroundPreparationIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TERMS = """
		{
		  "amount": 139000,
		  "currency": "KRW",
		  "billingPeriod": "ANNUAL",
		  "coveragePeriod": "P1Y",
		  "status": "PROJECT_CONFIRMED",
		  "installments": {
		    "count": 12,
		    "regularCount": 11,
		    "regularAmount": 11600,
		    "finalAmount": 11400,
		    "interval": "P1M"
		  }
		}
		""";

	@Autowired
	private PremiumPaymentPreparationService preparation;

	@Autowired
	private PremiumBillCreationService creation;

	@Autowired
	private PremiumAutoPaymentService autoPayments;

	@Autowired
	private JdbcTemplate jdbc;

	private long memberId;
	private long contractId;

	@BeforeEach
	void setUp() {
		String suffix = UUID.randomUUID().toString();
		LocalDateTime accepted = NOW.minusDays(1);

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Background Test Member',
			        'WORKER', 'DOMESTIC')
			""", "premium-background-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Background Product', 'Synthetic fixture', 'ACTIVE')
			""", "BACKGROUND-" + suffix);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			)
			values (?, 1, ?, 'Synthetic terms', ?,
			        '[]', '{}', '{"coveragePeriod":"P1Y"}', '{}', '{}')
			""", productId, NOW.minusDays(2), TERMS);

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		creation.createIfAbsent(memberId, contractId);

		// 자동출금 설정 시각과 같은 납기부터 처리할 수 있도록 준비한다.
		jdbc.update("""
			update premium_bill
			set due_at = ?
			where contract_id = ?
			  and installment_number = 1
			""", NOW, contractId);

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
	@DisplayName("자동출금 설정이 없으면 신규 출금을 선점하지 않는다")
	void skipsWhenNotConfigured() {
		Map<String, Object> before = row();

		assertThat(preparation.prepareAutomatic(candidate(1))).isEmpty();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("자동출금이 켜져 있고 납부일이 지났으면 최초 요청을 선점한다")
	void preparesAutomaticPayment() {
		autoPayments.enable(memberId, contractId);

		PremiumPaymentPlan.Execute plan = execute(preparation.prepareAutomatic(candidate(1)));

		assertThat(plan.recovery()).isFalse();
		assertThat(plan.memberId()).isEqualTo(memberId);
		assertThat(plan.request().contractId()).isEqualTo(contractId);
		assertThat(plan.request().installmentNumber()).isEqualTo(1);
		assertThat(plan.request().amount()).isEqualTo(11_600L);
		assertThat(plan.request().grantRef()).isEqualTo(GRANT_REF);
		assertThat(plan.sourceAccountRef()).isEqualTo(ACCOUNT_REF);

		assertThat(row().get("status")).isEqualTo("CONFIRMING");
		assertThat(row().get("lease_token")).isEqualTo(plan.leaseToken());
	}

	@Test
	@DisplayName("후보를 확보한 뒤 자동출금을 해제하면 신규 출금을 선점하지 않는다")
	void skipsCandidateDisabledBeforePreparation() {
		autoPayments.enable(memberId, contractId);

		PremiumPaymentCandidate selected = candidate(1);

		autoPayments.disable(memberId, contractId);

		Map<String, Object> before = row();

		assertThat(preparation.prepareAutomatic(selected)).isEmpty();

		assertThat(row()).isEqualTo(before);
		assertThat(row().get("status")).isEqualTo("READY");
		assertThat(row().get("requested_at")).isNull();
	}

	@Test
	@DisplayName("납부일이 오지 않은 회차는 자동출금으로 선점하지 않는다")
	void skipsFutureInstallment() {
		autoPayments.enable(memberId, contractId);

		assertThat(preparation.prepareAutomatic(candidate(2))).isEmpty();

		assertThat(jdbc.queryForObject("""
			select status
			from premium_bill
			where contract_id = ? and installment_number = 2
			""", String.class, contractId)).isEqualTo("READY");
	}

	@Test
	@DisplayName("신규 출금 재시도 예정 시각 전에는 자동출금을 선점하지 않는다")
	void skipsAutomaticPaymentBeforeRetryTime() {
		autoPayments.enable(memberId, contractId);

		jdbc.update("""
			update premium_bill
			set next_attempt_at = ?,
			    last_error_code = 'WONBANK_PREMIUM_UNAVAILABLE',
			    version = version + 1
			where contract_id = ? and installment_number = 1
			""", NOW.plusSeconds(30), contractId);

		Map<String, Object> before = row();

		assertThat(preparation.prepareAutomatic(candidate(1))).isEmpty();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("처리 중인 청구를 자동출금 경로에서 다시 선점하지 않는다")
	void skipsConfirmingBillInAutomaticPath() {
		autoPayments.enable(memberId, contractId);

		execute(preparation.prepareAutomatic(candidate(1)));

		Map<String, Object> before = row();

		assertThat(preparation.prepareAutomatic(candidate(1))).isEmpty();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("자동출금 해제와 계약 종료 및 역할 변경 후에도 기존 요청으로 결과 확인을 선점한다")
	void confirmsOriginalRequestAfterSettingsAndRoleChange() {
		autoPayments.enable(memberId, contractId);

		PremiumPaymentPlan.Execute first = execute(preparation.prepareAutomatic(candidate(1)));

		autoPayments.disable(memberId, contractId);

		jdbc.update("""
			update wonbank_account_link
			set unlinked_at = ?, version = version + 1
			where member_id = ? and purpose = 'PREMIUM_PAYMENT'
			""", NOW, memberId);

		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", contractId);

		jdbc.update("""
			update member
			set role = 'ADMIN'
			where id = ?
			""", memberId);

		expireLease();

		PremiumPaymentPlan.Execute recovered = execute(preparation.prepareConfirmation(candidate(1)));

		assertThat(recovered.recovery()).isTrue();
		assertThat(recovered.leaseToken()).isNotEqualTo(first.leaseToken());
		assertThat(recovered.request()).isEqualTo(first.request());
		assertThat(recovered.sourceAccountRef()).isEqualTo(first.sourceAccountRef());

		assertThat(jdbc.queryForObject("""
			select requested_at
			from premium_bill
			where contract_id = ? and installment_number = 1
			""", LocalDateTime.class, contractId)).isEqualTo(NOW);

		assertThat(row().get("lease_token")).isEqualTo(recovered.leaseToken());
	}

	@Test
	@DisplayName("현재 작업자의 선점이 유효하면 결과 확인을 다시 선점하지 않는다")
	void skipsConfirmationWhileLeaseIsActive() {
		preparation.prepare(memberId, contractId, 1);

		Map<String, Object> before = row();

		assertThat(preparation.prepareConfirmation(candidate(1))).isEmpty();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("결과 확인 재시도 예정 시각 전에는 선점하지 않는다")
	void skipsConfirmationBeforeRetryTime() {
		preparation.prepare(memberId, contractId, 1);

		jdbc.update("""
			update premium_bill
			set lease_token = null,
			    lease_until = null,
			    next_attempt_at = ?,
			    last_error_code = 'WONBANK_TIMEOUT',
			    version = version + 1
			where contract_id = ? and installment_number = 1
			""", NOW.plusSeconds(30), contractId);

		Map<String, Object> before = row();

		assertThat(preparation.prepareConfirmation(candidate(1))).isEmpty();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("아직 출금을 시작하지 않은 청구는 결과 확인으로 선점하지 않는다")
	void skipsReadyBillInConfirmationPath() {
		Map<String, Object> before = row();

		assertThat(preparation.prepareConfirmation(candidate(1))).isEmpty();

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("동시에 자동출금을 준비해도 한 작업자만 신규 출금을 선점한다")
	void claimsAutomaticPaymentOnlyOnce() throws Exception {
		autoPayments.enable(memberId, contractId);

		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<Optional<PremiumPaymentPlan>> first = executor.submit(() -> prepareConcurrently(ready, start));

			Future<Optional<PremiumPaymentPlan>> second = executor.submit(() -> prepareConcurrently(ready, start));

			try {
				assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();

				start.countDown();

				Optional<PremiumPaymentPlan> firstPlan = first.get(20, TimeUnit.SECONDS);

				Optional<PremiumPaymentPlan> secondPlan = second.get(20, TimeUnit.SECONDS);

				assertThat(Stream.of(firstPlan, secondPlan).filter(Optional::isPresent).count()).isEqualTo(1L);

				assertThat(Stream.of(firstPlan, secondPlan)
					.flatMap(Optional::stream)
					.filter(PremiumPaymentPlan.Execute.class::isInstance)
					.count()).isEqualTo(1L);
			} finally {
				start.countDown();
				first.cancel(true);
				second.cancel(true);
				executor.shutdownNow();
			}
		}

		assertThat(row().get("status")).isEqualTo("CONFIRMING");
		assertThat(row().get("lease_token")).isNotNull();

		assertThat(((Number)row().get("version")).longValue()).isEqualTo(1L);
	}

	private Optional<PremiumPaymentPlan> prepareConcurrently(CountDownLatch ready, CountDownLatch start) throws
		Exception {
		ready.countDown();

		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 실행 시작을 기다리지 못했습니다.");
		}

		return preparation.prepareAutomatic(candidate(1));
	}

	private PremiumPaymentCandidate candidate(int installmentNumber) {
		return new PremiumPaymentCandidate(memberId, contractId, installmentNumber);
	}

	private PremiumPaymentPlan.Execute execute(Optional<PremiumPaymentPlan> result) {
		assertThat(result).isPresent();

		PremiumPaymentPlan plan = result.orElseThrow();

		assertThat(plan).isInstanceOf(PremiumPaymentPlan.Execute.class);

		return (PremiumPaymentPlan.Execute)plan;
	}

	private void expireLease() {
		jdbc.update("""
			update premium_bill
			set lease_until = ?, version = version + 1
			where contract_id = ? and installment_number = 1
			""", NOW, contractId);
	}

	private Map<String, Object> row() {
		return jdbc.queryForMap("""
			select *
			from premium_bill
			where contract_id = ? and installment_number = 1
			""", contractId);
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
		Clock premiumBackgroundPreparationClock() {
			return Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		}
	}
}