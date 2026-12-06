package com.wonday.insurance.payout;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.wonday.insurance.banking.WonbankClaimPayoutResponse;
import com.wonday.insurance.payout.InsurancePayoutPlan.Execute;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험금 지급 결과 저장 MySQL 통합 테스트")
class InsurancePayoutResultStoreIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 3, 0);

	private static final long AMOUNT = 28_460L;

	@Autowired
	private InsurancePayoutPreparationService preparations;

	@Autowired
	private InsurancePayoutResultStore results;

	@Autowired
	private JdbcTemplate jdbc;

	@MockitoBean
	private Clock clock;

	private long memberId;
	private long claimId;
	private long payoutId;
	private long assessmentId;

	private String accountRef;
	private String grantRef;
	private String transactionRef;
	private String insurerRef;

	@BeforeEach
	void setUp() {
		at(NOW);

		accountRef = UUID.randomUUID().toString();
		grantRef = UUID.randomUUID().toString();
		transactionRef = UUID.randomUUID().toString();
		insurerRef = UUID.randomUUID().toString();

		createFixture();
	}

	@Test
	@DisplayName("성공 결과는 지급 건·청구·완료 이력을 함께 저장한다")
	void storesPaymentAndClaimTogether() {
		Execute plan = prepare();

		at(NOW.plusSeconds(2));

		boolean applied = results.complete(plan, response(AMOUNT));

		assertThat(applied).isTrue();

		Map<String, Object> payout = payout();

		assertThat(payout.get("status")).isEqualTo("PAID");
		assertThat(payout.get("transaction_ref")).isEqualTo(transactionRef);
		assertThat(payout.get("insurer_account_ref")).isEqualTo(insurerRef);
		assertThat(payout.get("lease_token")).isNull();
		assertThat(payout.get("lease_until")).isNull();
		assertThat(payout.get("next_attempt_at")).isNull();
		assertThat(payout.get("last_error_code")).isNull();

		assertThat(jdbc.queryForObject("""
			select paid_at
			from insurance_payout
			where id = ?
			""", LocalDateTime.class, payoutId)).isEqualTo(NOW.plusSeconds(1));

		assertThat(claim().get("status")).isEqualTo("PAID");
		assertThat(completedHistoryCount()).isEqualTo(1L);

		Map<String, Object> history = jdbc.queryForMap("""
			select assessment_id, actor_id, from_status, to_status, reason
			from claim_history
			where claim_case_id = ?
			  and action = 'PAYMENT_COMPLETED'
			""", claimId);

		assertThat(((Number)history.get("assessment_id")).longValue()).isEqualTo(assessmentId);
		assertThat(history.get("actor_id")).isNull();
		assertThat(history.get("from_status")).isEqualTo("APPROVED");
		assertThat(history.get("to_status")).isEqualTo("PAID");
		assertThat(history.get("reason").toString()).contains(transactionRef);
	}

	@Test
	@DisplayName("동일 성공 결과를 다시 저장해도 상태·버전·이력이 바뀌지 않는다")
	void keepsExistingResultOnReplay() {
		Execute plan = prepare();
		WonbankClaimPayoutResponse response = response(AMOUNT);

		at(NOW.plusSeconds(2));
		assertThat(results.complete(plan, response)).isTrue();

		Map<String, Object> payoutBefore = payout();
		Map<String, Object> claimBefore = claim();

		// 이미 지급 완료이므로 기존 선점 만료 이후의 중복 결과도 허용한다.
		at(NOW.plusMinutes(2));

		assertThat(results.complete(plan, response)).isTrue();

		assertThat(payout()).isEqualTo(payoutBefore);
		assertThat(claim()).isEqualTo(claimBefore);
		assertThat(completedHistoryCount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("다른 금액의 성공 결과는 지급 건과 청구를 변경하지 않는다")
	void rejectsMismatchedSuccess() {
		Execute plan = prepare();

		Map<String, Object> payoutBefore = payout();
		Map<String, Object> claimBefore = claim();

		at(NOW.plusSeconds(2));

		assertThatThrownBy(() -> results.complete(plan, response(AMOUNT + 1L))).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(payout()).isEqualTo(payoutBefore);
		assertThat(claim()).isEqualTo(claimBefore);
		assertThat(completedHistoryCount()).isZero();
	}

	@Test
	@DisplayName("선점 인계 후 이전 작업자의 완료와 재예약은 반영하지 않는다")
	void ignoresPreviousLeaseOwner() {
		Execute previous = prepare();

		at(NOW.plusSeconds(60));

		Execute current = prepare();

		assertThat(current.recovery()).isTrue();
		assertThat(current.leaseToken()).isNotEqualTo(previous.leaseToken());

		Map<String, Object> before = payout();

		assertThat(results.complete(previous, response(AMOUNT))).isFalse();
		assertThat(results.defer(previous, "WONBANK_TIMEOUT", 30L)).isFalse();

		assertThat(payout()).isEqualTo(before);
		assertThat(claim().get("status")).isEqualTo("APPROVED");
		assertThat(completedHistoryCount()).isZero();

		at(NOW.plusSeconds(61));

		assertThat(results.complete(current, response(AMOUNT))).isTrue();
		assertThat(payout().get("status")).isEqualTo("PAID");
		assertThat(claim().get("status")).isEqualTo("PAID");
		assertThat(completedHistoryCount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("응답 불명은 요청을 유지하고 재확인 시각을 저장한다")
	void defersConfirmation() {
		Execute plan = prepare();

		at(NOW.plusSeconds(2));

		assertThat(results.defer(plan, "WONBANK_TIMEOUT", 30L)).isTrue();

		Map<String, Object> saved = payout();

		assertThat(saved.get("status")).isEqualTo("CONFIRMING");
		assertThat(saved.get("external_member_id")).isEqualTo(Long.toString(memberId));
		assertThat(saved.get("destination_account_ref")).isEqualTo(accountRef);
		assertThat(saved.get("grant_ref")).isEqualTo(grantRef);
		assertThat(saved.get("last_error_code")).isEqualTo("WONBANK_TIMEOUT");
		assertThat(saved.get("lease_token")).isNull();
		assertThat(saved.get("lease_until")).isNull();
		assertThat(saved.get("transaction_ref")).isNull();

		assertThat(jdbc.queryForObject("""
			select next_attempt_at
			from insurance_payout
			where id = ?
			""", LocalDateTime.class, payoutId)).isEqualTo(NOW.plusSeconds(32));

		assertThat(claim().get("status")).isEqualTo("APPROVED");
		assertThat(completedHistoryCount()).isZero();

		at(NOW.plusSeconds(31));

		assertThat(preparations.prepare(claimId)).isInstanceOf(InsurancePayoutPlan.Waiting.class);

		at(NOW.plusSeconds(32));

		Execute recovery = prepare();

		assertThat(recovery.recovery()).isTrue();
		assertThat(recovery.request()).isEqualTo(plan.request());
	}

	@Test
	@DisplayName("회원 역할과 계좌 설정이 변경돼도 이미 발생한 지급 성공을 저장한다")
	void storesSuccessAfterLocalSettingsChange() {
		Execute plan = prepare();

		jdbc.update("""
			update member
			set role = 'ADMIN'
			where id = ?
			""", memberId);

		jdbc.update("""
			update wonbank_account_link
			set unlinked_at = ?,
			    version = version + 1
			where member_id = ?
			  and purpose = 'PAYOUT_RECEIVE'
			""", NOW.plusSeconds(1), memberId);

		at(NOW.plusSeconds(2));

		assertThat(results.complete(plan, response(AMOUNT))).isTrue();

		assertThat(payout().get("status")).isEqualTo("PAID");
		assertThat(claim().get("status")).isEqualTo("PAID");
		assertThat(completedHistoryCount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("완료 이력 저장이 실패하면 지급·청구·선점·버전을 모두 롤백한다")
	void rollsBackWhenHistoryInsertFails() {
		Execute plan = prepare();

		Map<String, Object> payoutBefore = payout();
		Map<String, Object> claimBefore = claim();

		String triggerName = "fail_payout_history_" + UUID.randomUUID().toString().replace("-", "");

		jdbc.execute("""
			CREATE TRIGGER %s
			BEFORE INSERT ON claim_history
			FOR EACH ROW
			BEGIN
			    IF NEW.claim_case_id = %d
			       AND NEW.action = 'PAYMENT_COMPLETED' THEN
			        SIGNAL SQLSTATE '45000'
			            SET MESSAGE_TEXT = 'forced-payout-history-failure';
			    END IF;
			END
			""".formatted(triggerName, claimId));

		try {
			at(NOW.plusSeconds(2));

			assertThatThrownBy(() -> results.complete(plan, response(AMOUNT))).isInstanceOf(RuntimeException.class)
				.hasStackTraceContaining("forced-payout-history-failure");

			assertThat(payout()).isEqualTo(payoutBefore);
			assertThat(claim()).isEqualTo(claimBefore);
			assertThat(completedHistoryCount()).isZero();
		} finally {
			jdbc.execute("DROP TRIGGER IF EXISTS " + triggerName);
		}

		// 저장 실패로 선점도 롤백됐으므로 같은 작업자가 다시 반영할 수 있다.
		assertThat(results.complete(plan, response(AMOUNT))).isTrue();

		assertThat(payout().get("status")).isEqualTo("PAID");
		assertThat(claim().get("status")).isEqualTo("PAID");
		assertThat(completedHistoryCount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("지급 완료 후 늦은 오류 응답은 완료 상태를 되돌리지 않는다")
	void ignoresLateFailureAfterSuccess() {
		Execute plan = prepare();

		at(NOW.plusSeconds(2));

		assertThat(results.complete(plan, response(AMOUNT))).isTrue();

		Map<String, Object> before = payout();

		assertThat(results.defer(plan, "WONBANK_TIMEOUT", 30L)).isFalse();

		assertThat(payout()).isEqualTo(before);
		assertThat(claim().get("status")).isEqualTo("PAID");
		assertThat(completedHistoryCount()).isEqualTo(1L);
	}

	private Execute prepare() {
		InsurancePayoutPlan plan = preparations.prepare(claimId);

		assertThat(plan).isInstanceOf(Execute.class);

		return (Execute)plan;
	}

	private WonbankClaimPayoutResponse response(long amount) {
		return new WonbankClaimPayoutResponse(payoutId, transactionRef, insurerRef, accountRef, amount, "KRW",
			NOW.plusSeconds(1).atOffset(ZoneOffset.UTC));
	}

	private void at(LocalDateTime nowUtc) {
		when(clock.instant()).thenReturn(nowUtc.toInstant(ZoneOffset.UTC));
	}

	private Map<String, Object> payout() {
		return jdbc.queryForMap("""
			select *
			from insurance_payout
			where id = ?
			""", payoutId);
	}

	private Map<String, Object> claim() {
		return jdbc.queryForMap("""
			select status, updated_at
			from claim_case
			where id = ?
			""", claimId);
	}

	private long completedHistoryCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from claim_history
			where claim_case_id = ?
			  and action = 'PAYMENT_COMPLETED'
			""", Long.class, claimId));
	}

	private void createFixture() {
		String suffix = UUID.randomUUID().toString();

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			) values (
			    ?, 'unused-test-hash', '지급 테스트 회원',
			    'WORKER', 'DOMESTIC'
			)
			""", "result-worker-" + suffix);

		long adminId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			) values (
			    ?, 'unused-test-hash', '지급 테스트 관리자',
			    'ADMIN', 'DOMESTIC'
			)
			""", "result-admin-" + suffix);

		long platformLinkId = insert("""
			insert into platform_link (
			    member_id, platform_worker_id,
			    consent_version, consented_at
			) values (?, ?, 'test-v1', ?)
			""", memberId, memberId, NOW.minusDays(1));

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			) values (
			    ?, '지급 테스트 상품', '테스트 전용', 'ACTIVE'
			)
			""", "result-" + suffix);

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

		assessmentId = insert("""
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
			    ?, '지급 결과 테스트', ?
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