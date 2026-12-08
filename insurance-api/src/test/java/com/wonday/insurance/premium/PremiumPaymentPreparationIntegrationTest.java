package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import com.wonday.insurance.banklink.WonbankAccountLinkException;
import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;
import com.wonday.insurance.premium.PremiumPaymentPlan.Waiting;
import com.wonday.insurance.support.IntegrationTestSupport;
import com.wonday.insurance.support.TestClocks;

/* kwp6zgnrsh */
@DisplayName("보험료 수납 준비 MySQL 통합 테스트")
class PremiumPaymentPreparationIntegrationTest extends IntegrationTestSupport {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TRANSACTION_REF = "44444444-4444-4444-8444-444444444444";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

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
	private JdbcTemplate jdbc;

	private long memberId;
	private long contractId;

	@BeforeEach
	void setUp() {
		TestClocks.fix(clock, NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		String suffix = UUID.randomUUID().toString();

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Preparation Test Member',
			        'WORKER', 'DOMESTIC')
			""", "premium-preparation-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Preparation Product', 'Synthetic fixture', 'ACTIVE')
			""", "PREPARATION-" + suffix);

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

		LocalDateTime accepted = NOW.minusDays(1);

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		creation.createIfAbsent(memberId, contractId);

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

	@ParameterizedTest
	@ValueSource(longs = {0L, 3_000L, 11_600L})
	@DisplayName("최초 선택 금액을 커밋하고 입력 생략 복구에서도 같은 금액을 전송한다")
	void preservesHoneySnapshotInDatabaseAndRecovery(long honey) {
		Execute initial = execute(preparation.prepare(memberId, contractId, 1, honey));
		assertThat(initial.request().honeyAmount()).isEqualTo(honey);
		assertThat(initial.request().cashAmount()).isEqualTo(11_600L - honey);
		assertThat(row().get("honey_amount")).isEqualTo(honey);
		TestClocks.fix(clock, NOW.plusSeconds(61).toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		Execute recovered = execute(prepare());
		assertThat(recovered.recovery()).isTrue();
		assertThat(recovered.request()).isEqualTo(initial.request());
		assertThat(row().get("honey_amount")).isEqualTo(honey);
	}

	@Test
	@DisplayName("처리 중 사용액을 바꾸면 선점 갱신 없이 거절한다")
	void rejectsChangedSelectionBeforeWaitingOrRecovery() {
		preparation.prepare(memberId, contractId, 1, 3_000L);
		Map<String, Object> before = row();
		assertThatThrownBy(() -> preparation.prepare(memberId, contractId, 1, 4_000L))
			.isInstanceOfSatisfying(PremiumBillingException.class,
				error -> assertThat(error.getCode()).isEqualTo("PREMIUM_PAYMENT_SELECTION_CONFLICT"));
		assertThat(row()).isEqualTo(before);
		TestClocks.fix(clock, NOW.plusSeconds(61).toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		assertThatThrownBy(() -> preparation.prepare(memberId, contractId, 1, 0L))
			.isInstanceOf(PremiumBillingException.class);
		assertThat(row()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(longs = {-1L, 11_601L})
	@DisplayName("잘못된 선택은 DB 청구와 선점을 변경하지 않는다")
	void invalidHoneyDoesNotStartPayment(long honey) {
		Map<String, Object> before = row();
		assertThatThrownBy(() -> preparation.prepare(memberId, contractId, 1, honey))
			.isInstanceOf(PremiumBillingException.class);
		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("MySQL에서도 음수와 청구 금액 초과 꿀머니를 거절한다")
	void databaseRejectsInvalidHoney() {
		for (long honey : new long[] {-1L, 11_601L}) {
			assertThatThrownBy(() -> jdbc.update("update premium_bill set honey_amount=? where contract_id=? and installment_number=1",
				honey, contractId)).rootCause().isInstanceOfSatisfying(java.sql.SQLException.class,
				error -> assertThat(error.getErrorCode()).isEqualTo(3819));
		}
		assertThat(row().get("honey_amount")).isNull();
	}

	@Test
	@DisplayName("최초 수납 준비는 요청 스냅샷과 선점을 커밋한다")
	void preparesInitialPayment() {
		Execute plan = execute(prepare());

		assertThat(plan.memberId()).isEqualTo(memberId);
		assertThat(plan.recovery()).isFalse();
		assertThat(plan.request().contractId()).isEqualTo(contractId);
		assertThat(plan.request().installmentNumber()).isEqualTo(1);
		assertThat(plan.request().externalMemberId()).isEqualTo(Long.toString(memberId));
		assertThat(plan.request().grantRef()).isEqualTo(GRANT_REF);
		assertThat(plan.request().amount()).isEqualTo(11_600L);
		assertThat(plan.sourceAccountRef()).isEqualTo(ACCOUNT_REF);

		Map<String, Object> saved = row();

		assertThat(saved.get("status")).isEqualTo("CONFIRMING");
		assertThat(saved.get("external_member_id")).isEqualTo(Long.toString(memberId));
		assertThat(saved.get("source_account_ref")).isEqualTo(ACCOUNT_REF);
		assertThat(saved.get("grant_ref")).isEqualTo(GRANT_REF);
		assertThat(saved.get("lease_token")).isEqualTo(plan.leaseToken());

		assertThat(jdbc.queryForObject("""
			select lease_until
			from premium_bill
			where id = ?
			""", LocalDateTime.class, plan.billId())).isEqualTo(NOW.plusSeconds(60));
	}

	@Test
	@DisplayName("유효한 선점이 있으면 새 요청을 만들지 않고 대기 상태를 반환한다")
	void waitsForCurrentWorker() {
		prepare();
		Map<String, Object> before = row();

		assertThat(prepare()).isInstanceOf(Waiting.class);

		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("납부 예정일 이전 회차는 선점하지 않는다")
	void rejectsFutureInstallment() {
		assertThatThrownBy(() -> preparation.prepare(memberId, contractId, 2)).isInstanceOfSatisfying(
			PremiumBillingException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
				assertThat(exception.getCode()).isEqualTo("PREMIUM_PAYMENT_NOT_DUE");
			});

		assertThat(jdbc.queryForObject("""
			select status
			from premium_bill
			where contract_id = ? and installment_number = 2
			""", String.class, contractId)).isEqualTo("READY");
	}

	@Test
	@DisplayName("선점 만료 후 현재 설정이 해제돼도 기존 스냅샷으로 복구한다")
	void recoversUsingOriginalSnapshot() {
		Execute first = execute(prepare());

		expireLease();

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

		Execute recovered = execute(prepare());

		assertThat(recovered.recovery()).isTrue();
		assertThat(recovered.leaseToken()).isNotEqualTo(first.leaseToken());
		assertThat(recovered.request()).isEqualTo(first.request());
		assertThat(recovered.sourceAccountRef()).isEqualTo(first.sourceAccountRef());

		assertThat(jdbc.queryForObject("""
			select requested_at
			from premium_bill
			where id = ?
			""", LocalDateTime.class, recovered.billId())).isEqualTo(NOW);
	}

	@Test
	@DisplayName("다음 재확인 시각 전에는 새 선점을 만들지 않는다")
	void waitsForScheduledConfirmation() {
		prepare();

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

		assertThat(prepare()).isInstanceOf(Waiting.class);
		assertThat(row()).isEqualTo(before);
	}

	@Test
	@DisplayName("이미 납부된 청구는 계약 종료나 현재 계좌 해제와 무관하게 반환한다")
	void returnsAlreadyPaid() {
		prepare();

		jdbc.update("""
			update premium_bill
			set status = 'PAID',
			    transaction_ref = ?,
			    insurer_account_ref = ?,
			    completed_at = ?,
			    lease_token = null,
			    lease_until = null,
			    version = version + 1
			where contract_id = ? and installment_number = 1
			""", TRANSACTION_REF, INSURER_REF, NOW, contractId);

		jdbc.update("""
			update wonbank_account_link
			set unlinked_at = ?
			where member_id = ?
			""", NOW, memberId);

		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", contractId);

		Map<String, Object> before = row();

		PremiumPaymentPlan plan = prepare();

		assertThat(plan).isInstanceOfSatisfying(PremiumPaymentPlan.AlreadyPaid.class, paid -> {
			assertThat(paid.bill().status()).isEqualTo("PAID");
			assertThat(paid.bill().transactionRef()).isEqualTo(TRANSACTION_REF);
		});

		assertThat(row()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing", "unlinked", "expired"})
	@DisplayName("최초 수납의 계좌 설정이 사용 불가하면 청구 변경도 롤백한다")
	void rejectsUnavailableInitialAccount(String kind) {
		switch (kind) {
			case "missing" -> jdbc.update("delete from wonbank_account_link where member_id = ?", memberId);
			case "unlinked" -> jdbc.update("""
				update wonbank_account_link
				set unlinked_at = ?
				where member_id = ?
				""", NOW, memberId);
			case "expired" -> jdbc.update("""
				update wonbank_account_link
				set expires_at = ?
				where member_id = ?
				""", NOW, memberId);
			default -> throw new IllegalArgumentException(kind);
		}

		Map<String, Object> before = row();

		assertThatThrownBy(this::prepare).isInstanceOf(WonbankAccountLinkException.class);

		assertThat(row()).isEqualTo(before);
		assertThat(row().get("status")).isEqualTo("READY");
		assertThat(row().get("requested_at")).isNull();
	}

	@Test
	@DisplayName("동시 요청 중 한 건만 선점하고 나머지는 대기 상태를 반환한다")
	void claimsOnlyOneWorker() throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<PremiumPaymentPlan> first = executor.submit(() -> prepareConcurrently(ready, start));
			Future<PremiumPaymentPlan> second = executor.submit(() -> prepareConcurrently(ready, start));

			try {
				assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
				start.countDown();

				PremiumPaymentPlan firstPlan = first.get(20, TimeUnit.SECONDS);

				PremiumPaymentPlan secondPlan = second.get(20, TimeUnit.SECONDS);

				assertThat(Stream.of(firstPlan, secondPlan).filter(Execute.class::isInstance).count()).isEqualTo(1);

				assertThat(Stream.of(firstPlan, secondPlan).filter(Waiting.class::isInstance).count()).isEqualTo(1);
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

	@Test
	@DisplayName("새 출금 준비는 청구에 저장된 시도 번호를 실행 계획에 포함한다")
	void includesPersistedAttemptNumberInExecutionPlan() {
		// 원뱅킹의 다음 시도 허용을 반영한 상태를 테스트 데이터로 준비한다.
		jdbc.update("""
			update premium_bill
			set payment_attempt_number = 2,
			    version = version + 1
			where contract_id = ?
			  and installment_number = 1
			""", contractId);

		Execute execution = execute(prepare());

		assertThat(execution.request().attemptNumber()).isEqualTo(2L);
		assertThat(execution.request().contractId()).isEqualTo(contractId);
		assertThat(execution.request().installmentNumber()).isEqualTo(1L);

		assertThat(execution.recovery()).isFalse();
		assertThat(row().get("status")).isEqualTo("CONFIRMING");
	}

	@Test
	@DisplayName("결과 확인 선점을 인계해도 기존 요청의 시도 번호를 유지한다")
	void preservesAttemptNumberDuringRecovery() {
		jdbc.update("""
			update premium_bill
			set payment_attempt_number = 2,
			    version = version + 1
			where contract_id = ?
			  and installment_number = 1
			""", contractId);

		Execute first = execute(prepare());

		expireLease();

		Execute recovered = execute(prepare());

		assertThat(recovered.recovery()).isTrue();
		assertThat(recovered.request().attemptNumber()).isEqualTo(2L);
		assertThat(recovered.request()).isEqualTo(first.request());
		assertThat(recovered.leaseToken()).isNotEqualTo(first.leaseToken());
	}

	private PremiumPaymentPlan prepare() {
		return preparation.prepare(memberId, contractId, 1);
	}

	private Execute execute(PremiumPaymentPlan plan) {
		assertThat(plan).isInstanceOf(Execute.class);
		return (Execute)plan;
	}

	private PremiumPaymentPlan prepareConcurrently(CountDownLatch ready, CountDownLatch start) throws Exception {
		ready.countDown();

		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 실행 시작을 기다리지 못했습니다.");
		}

		return prepare();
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
}