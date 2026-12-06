package com.wonday.insurance.payout;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.wonday.insurance.banklink.WonbankAccountLinkException;
import com.wonday.insurance.payout.InsurancePayoutPlan.Execute;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험금 지급 준비 MySQL 통합 테스트")
class InsurancePayoutPreparationIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 3, 0);

	private static final long AMOUNT = 28_460L;

	@Autowired
	private InsurancePayoutPreparationService preparations;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private InsurancePayoutCandidateReader candidates;

	@Autowired
	private InsurancePayoutStartRetryStore retries;

	@MockitoBean
	private Clock clock;

	private long memberId;
	private long claimId;
	private long payoutId;

	private String accountRef;
	private String grantRef;

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));

		accountRef = UUID.randomUUID().toString();
		grantRef = UUID.randomUUID().toString();

		createFixture();
	}

	@Test
	@DisplayName("신규 지급은 승인 금액과 수령 계좌를 고정하고 선점한다")
	void preparesNewPayment() {
		InsurancePayoutPlan plan = preparations.prepare(claimId);

		assertThat(plan).isInstanceOf(Execute.class);

		Execute execute = (Execute)plan;

		assertThat(execute.claimCaseId()).isEqualTo(claimId);
		assertThat(execute.payoutId()).isEqualTo(payoutId);
		assertThat(execute.recovery()).isFalse();

		assertThat(execute.request().payoutId()).isEqualTo(payoutId);
		assertThat(execute.request().externalMemberId()).isEqualTo(Long.toString(memberId));
		assertThat(execute.request().grantRef()).isEqualTo(grantRef);
		assertThat(execute.request().amount()).isEqualTo(AMOUNT);

		assertThat(execute.destinationAccountRef()).isEqualTo(accountRef);

		Map<String, Object> saved = payout();

		assertThat(saved.get("status")).isEqualTo("CONFIRMING");
		assertThat(saved.get("external_member_id")).isEqualTo(Long.toString(memberId));
		assertThat(saved.get("destination_account_ref")).isEqualTo(accountRef);
		assertThat(saved.get("grant_ref")).isEqualTo(grantRef);
		assertThat(saved.get("lease_token")).isEqualTo(execute.leaseToken());
		assertThat(saved.get("transaction_ref")).isNull();
		assertThat(saved.get("paid_at")).isNull();

		assertThat(jdbc.queryForObject("""
			select requested_at
			from insurance_payout
			where id = ?
			""", LocalDateTime.class, payoutId)).isEqualTo(NOW);

		assertThat(jdbc.queryForObject("""
			select lease_until
			from insurance_payout
			where id = ?
			""", LocalDateTime.class, payoutId)).isEqualTo(NOW.plusSeconds(60));
	}

	@Test
	@DisplayName("유효한 선점이 있으면 기존 요청과 선점을 변경하지 않는다")
	void waitsForCurrentWorker() {
		Execute first = (Execute)preparations.prepare(claimId);

		Map<String, Object> before = payout();

		InsurancePayoutPlan second = preparations.prepare(claimId);

		assertThat(second).isEqualTo(new InsurancePayoutPlan.Waiting(payoutId));

		assertThat(payout()).isEqualTo(before);
		assertThat(payout().get("lease_token")).isEqualTo(first.leaseToken());
	}

	@Test
	@DisplayName("동시 지급 준비는 한 작업자만 실행 계획을 받는다")
	void onlyOneConcurrentWorkerExecutes() throws Exception {
		CountDownLatch start = new CountDownLatch(1);

		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<InsurancePayoutPlan> first = executor.submit(() -> {
				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("동시 실행 대기 시간 초과");
				}

				return preparations.prepare(claimId);
			});

			Future<InsurancePayoutPlan> second = executor.submit(() -> {
				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("동시 실행 대기 시간 초과");
				}

				return preparations.prepare(claimId);
			});

			start.countDown();

			List<InsurancePayoutPlan> plans = List.of(first.get(20, TimeUnit.SECONDS),
				second.get(20, TimeUnit.SECONDS));

			long executions = plans.stream().filter(Execute.class::isInstance).count();

			long waiting = plans.stream().filter(InsurancePayoutPlan.Waiting.class::isInstance).count();

			assertThat(executions).isEqualTo(1L);
			assertThat(waiting).isEqualTo(1L);

			Execute owner = plans.stream()
				.filter(Execute.class::isInstance)
				.map(Execute.class::cast)
				.findFirst()
				.orElseThrow();

			assertThat(payout().get("lease_token")).isEqualTo(owner.leaseToken());

			assertThat(jdbc.queryForObject("""
				select count(*)
				from insurance_payout
				where claim_case_id = ?
				""", Long.class, claimId)).isEqualTo(1L);
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("선점 만료 후 계좌 설정이 변경돼도 원래 요청으로 복구한다")
	void recoversOriginalSnapshot() {
		Execute first = (Execute)preparations.prepare(claimId);

		// 사용자가 현재 수령 계좌와 동의를 변경한 상황을 재현한다.
		String replacementAccount = UUID.randomUUID().toString();
		String replacementGrant = UUID.randomUUID().toString();

		jdbc.update("""
			update wonbank_account_link
			set account_ref = ?,
			    grant_ref = ?,
			    version = version + 1
			where member_id = ?
			  and purpose = 'PAYOUT_RECEIVE'
			""", replacementAccount, replacementGrant, memberId);

		when(clock.instant()).thenReturn(NOW.plusSeconds(60).toInstant(ZoneOffset.UTC));

		Execute recovered = (Execute)preparations.prepare(claimId);

		assertThat(recovered.recovery()).isTrue();
		assertThat(recovered.leaseToken()).isNotEqualTo(first.leaseToken());

		assertThat(recovered.request()).isEqualTo(first.request());
		assertThat(recovered.destinationAccountRef()).isEqualTo(accountRef);

		Map<String, Object> saved = payout();

		assertThat(saved.get("grant_ref")).isEqualTo(grantRef);
		assertThat(saved.get("destination_account_ref")).isEqualTo(accountRef);

		assertThat(jdbc.queryForObject("""
			select requested_at
			from insurance_payout
			where id = ?
			""", LocalDateTime.class, payoutId)).isEqualTo(NOW);
	}

	@Test
	@DisplayName("수령 동의가 해제된 신규 지급은 준비 정보를 남기지 않는다")
	void rollsBackWhenAccountIsUnlinked() {
		jdbc.update("""
			update wonbank_account_link
			set unlinked_at = ?,
			    version = version + 1
			where member_id = ?
			  and purpose = 'PAYOUT_RECEIVE'
			""", NOW, memberId);

		Map<String, Object> before = payout();

		assertThatThrownBy(() -> preparations.prepare(claimId)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class,
			exception -> assertThat(exception.getCode()).isEqualTo("WONBANK_PAYOUT_ACCOUNT_REQUIRED"));

		assertThat(payout()).isEqualTo(before);
		assertThat(payout().get("status")).isEqualTo("READY");
	}

	@Test
	@DisplayName("승인된 READY 지급 건은 배치 후보에 포함된다")
	void selectsApprovedReadyPayment() {
		assertThat(candidates.findCandidates(20)).contains(claimId);
	}

	@Test
	@DisplayName("최종 승인 상태가 아닌 청구는 배치 후보에서 제외한다")
	void excludesUnapprovedClaim() {
		jdbc.update("""
			update claim_case
			set status = 'REVIEWING'
			where id = ?
			""", claimId);

		assertThat(candidates.findCandidates(20)).doesNotContain(claimId);
	}

	@Test
	@DisplayName("선점이 유효하면 제외하고 만료 시각부터 복구 후보에 포함한다")
	void selectsRecoveryAtLeaseExpiration() {
		preparations.prepare(claimId);

		assertThat(candidates.findCandidates(20)).doesNotContain(claimId);

		when(clock.instant()).thenReturn(NOW.plusSeconds(59).toInstant(ZoneOffset.UTC));

		assertThat(candidates.findCandidates(20)).doesNotContain(claimId);

		when(clock.instant()).thenReturn(NOW.plusSeconds(60).toInstant(ZoneOffset.UTC));

		assertThat(candidates.findCandidates(20)).contains(claimId);
	}

	@Test
	@DisplayName("지급 시작 실패를 재예약하면 예정 시각까지 후보에서 제외한다")
	void excludesReadyPaymentUntilRetryTime() {
		retries.defer(claimId);

		Map<String, Object> saved = payout();

		assertThat(saved.get("status")).isEqualTo("READY");
		assertThat(saved.get("last_error_code")).isEqualTo("PAYOUT_START_UNAVAILABLE");
		assertThat(saved.get("requested_at")).isNull();
		assertThat(saved.get("lease_token")).isNull();

		assertThat(candidates.findCandidates(20)).doesNotContain(claimId);

		when(clock.instant()).thenReturn(NOW.plusSeconds(59).toInstant(ZoneOffset.UTC));

		assertThat(candidates.findCandidates(20)).doesNotContain(claimId);

		when(clock.instant()).thenReturn(NOW.plusSeconds(60).toInstant(ZoneOffset.UTC));

		assertThat(candidates.findCandidates(20)).contains(claimId);
	}

	@Test
	@DisplayName("이미 재예약한 READY 건의 예정 시각을 반복 호출로 미루지 않는다")
	void preservesExistingStartRetryTime() {
		retries.defer(claimId);

		Map<String, Object> before = payout();

		when(clock.instant()).thenReturn(NOW.plusSeconds(10).toInstant(ZoneOffset.UTC));

		retries.defer(claimId);

		assertThat(payout()).isEqualTo(before);
	}

	@Test
	@DisplayName("이미 요청한 CONFIRMING 건은 신규 지급 재예약으로 변경하지 않는다")
	void doesNotResetConfirmingPayment() {
		preparations.prepare(claimId);

		Map<String, Object> before = payout();

		retries.defer(claimId);

		assertThat(payout()).isEqualTo(before);
	}

	@Test
	@DisplayName("배치 한도가 1이어도 재시도 건보다 신규 지급에 처리 기회를 준다")
	void doesNotLetRetryBlockNewReadyPayment() {
		long failedClaimId = claimId;

		retries.defer(failedClaimId);

		// 같은 테스트 DB에 독립된 승인 지급 건을 하나 더 만든다.
		createFixture();

		long newClaimId = claimId;

		// 먼저 실패한 지급 건도 다시 처리 가능한 시각으로 이동한다.
		when(clock.instant()).thenReturn(NOW.plusSeconds(60).toInstant(ZoneOffset.UTC));

		assertThat(candidates.findCandidates(1)).containsExactly(newClaimId);

		assertThat(candidates.findCandidates(20)).contains(newClaimId, failedClaimId);
	}

	private Map<String, Object> payout() {
		return jdbc.queryForMap("""
			select *
			from insurance_payout
			where id = ?
			""", payoutId);
	}

	private void createFixture() {
		String suffix = UUID.randomUUID().toString();

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			) values (?, 'unused-test-hash', '지급 테스트 회원',
			          'WORKER', 'DOMESTIC')
			""", "payout-worker-" + suffix);

		long adminId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			) values (?, 'unused-test-hash', '지급 테스트 관리자',
			          'ADMIN', 'DOMESTIC')
			""", "payout-admin-" + suffix);

		long platformLinkId = insert("""
			insert into platform_link (
			    member_id, platform_worker_id,
			    consent_version, consented_at
			) values (?, ?, 'test-v1', ?)
			""", memberId, memberId, NOW.minusDays(1));

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			) values (?, '지급 테스트 상품', '테스트 전용', 'ACTIVE')
			""", "payout-" + suffix);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			) values (
			    ?, 1, ?, '테스트 약관', '{}',
			    '[]', '{}', '{}', '{}', '{}'
			)
			""", productId, NOW.minusDays(1));

		long contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id, terms_accepted,
			    accepted_at, coverage_from, coverage_to, status
			) values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, NOW.minusDays(1), NOW.minusDays(1), NOW.plusYears(1));

		long eventId = insert("""
			insert into platform_work_event (
			    platform_link_id, source_change_id, source_version,
			    platform_assignment_id, event_type, reason_code,
			    occurred_at, source_updated_at, received_at,
			    intake_next_attempt_at, source_payload, work_snapshot
			) values (
			    ?, ?, '1', ?, 'CANCELLED', 'WEATHER',
			    ?, ?, ?, ?, '{}', '{}'
			)
			""", platformLinkId, memberId, memberId, NOW.minusHours(1), NOW.minusHours(1), NOW, NOW);

		claimId = insert("""
			insert into claim_case (
			    contract_id, platform_assignment_id, trigger_event_id,
			    opened_via, work_snapshot, status, opened_at, updated_at
			) values (?, ?, ?, 'AUTO', '{}', 'APPROVED', ?, ?)
			""", contractId, memberId, eventId, NOW, NOW);

		Long stationId = jdbc.queryForObject("""
			select id
			from weather_station
			where provider = 'RDA'
			  and station_code = '486803A001'
			""", Long.class);

		long assessmentId = insert("""
			insert into risk_assessment (
			    claim_case_id, revision_no, work_event_id, station_id,
			    window_start_at, window_end_at,
			    weather_features_json, data_quality_json,
			    rule_version, index_results_json,
			    calculated_amount, decision_reason, calculated_at
			) values (
			    ?, 1, ?, ?, ?, ?,
			    '{}', '{}', 'test-v1',
			    '{"target_index":"R1","score":75,"status":"CALCULATED"}',
			    ?, '지급 준비 테스트', ?
			)
			""", claimId, eventId, Objects.requireNonNull(stationId), NOW.minusDays(1), NOW, AMOUNT, NOW);

		long bandId = insert("""
			insert into claim_payout_band (
			    product_version_id, work_group_id, target_index,
			    score_from, score_to, amount_krw, rule_version
			) values (
			    ?, 'OPEN_FIELD_HARVEST', 'R1',
			    0, 100, ?, 'test-v1'
			)
			""", versionId, AMOUNT);

		jdbc.update("""
			insert into claim_approval (
			    claim_case_id, assessment_id, payout_band_id,
			    approved_by, amount_krw, decision_snapshot,
			    reason, approved_at
			) values (?, ?, ?, ?, ?, '{}', '테스트 승인', ?)
			""", claimId, assessmentId, bandId, adminId, AMOUNT, NOW);

		payoutId = insert("""
			insert into insurance_payout (
			    claim_case_id, approved_assessment_id,
			    amount, status
			) values (?, ?, ?, 'READY')
			""", claimId, assessmentId, AMOUNT);

		long memberLinkId = insert("""
			insert into wonbank_member_link (
			    member_id, wonbank_link_id, wonbank_customer_ref,
			    linked_at, last_verified_at
			) values (?, ?, ?, ?, ?)
			""", memberId, memberId, UUID.randomUUID().toString(), NOW.minusMinutes(1), NOW.minusMinutes(1));

		jdbc.update("""
			insert into wonbank_account_link (
			    member_id, member_link_id, purpose,
			    account_ref, grant_ref, consent_version,
			    linked_at, verified_at, version
			) values (
			    ?, ?, 'PAYOUT_RECEIVE',
			    ?, ?, 'v1', ?, ?, 0
			)
			""", memberId, memberLinkId, accountRef, grantRef, NOW.minusMinutes(1), NOW.minusMinutes(1));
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