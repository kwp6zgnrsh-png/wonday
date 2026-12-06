package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.wonday.insurance.payout.InsurancePayoutExecutionService;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.payout.recovery-enabled=false",
	"insurance.assessment.enabled=false", "insurance.farm.polling.enabled=false",
	"spring.rabbitmq.password=unused-test-password"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("원뱅킹 보험금 콜백 결과 반영 MySQL 통합 테스트")
class WonbankCallbackProcessingIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 3, 0);

	private static final long AMOUNT = 28_460L;

	@Autowired
	private WonbankCallbackReceiveService receivers;

	@Autowired
	private WonbankCallbackInboxProcessor processor;

	@Autowired
	private InsurancePayoutExecutionService executions;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper json;

	@MockitoBean
	private WonbankHttpClient http;

	@MockitoBean
	private Clock clock;

	private long memberId;
	private long claimId;
	private long payoutId;

	private String transactionRef;
	private String insurerRef;
	private String accountRef;

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));

		transactionRef = UUID.randomUUID().toString();
		insurerRef = UUID.randomUUID().toString();
		accountRef = UUID.randomUUID().toString();

		createFixture();
	}

	@Test
	@DisplayName("활성 선점 중에도 인증된 성공 콜백으로 지급과 청구를 완료한다")
	void completesPaymentFromCallback() {
		long inboxId = receive(AMOUNT);

		assertThat(processor.process(inboxId)).isTrue();

		assertCompleted(inboxId);

		assertThat(payout().get("transaction_ref")).isEqualTo(transactionRef);
		assertThat(payout().get("lease_token")).isNull();
		assertThat(payout().get("lease_until")).isNull();

		// 같은 수신함 기록을 다시 처리해도 상태·버전·이력이 유지된다.
		Map<String, Object> before = payout();

		assertThat(processor.process(inboxId)).isTrue();

		assertThat(payout()).isEqualTo(before);
		assertThat(historyCount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("같은 거래가 다른 이벤트 ID로 도착해도 지급 완료 이력은 한 건이다")
	void acceptsSameTransactionWithAnotherEventId() {
		long first = receive(AMOUNT);
		long second = receive(AMOUNT);

		assertThat(first).isNotEqualTo(second);

		assertThat(processor.process(first)).isTrue();

		Map<String, Object> before = payout();

		assertThat(processor.process(second)).isTrue();

		assertThat(payout()).isEqualTo(before);
		assertThat(historyCount()).isEqualTo(1L);

		assertCompleted(first);
		assertCompleted(second);
	}

	@Test
	@DisplayName("다른 금액의 콜백은 지급과 청구를 변경하지 않고 수신함에 남긴다")
	void rejectsMismatchedAmount() {
		long inboxId = receive(AMOUNT + 1L);

		Map<String, Object> before = payout();

		assertThatThrownBy(() -> processor.process(inboxId)).isInstanceOf(IllegalArgumentException.class);

		assertThat(payout()).isEqualTo(before);
		assertThat(claimStatus()).isEqualTo("APPROVED");
		assertThat(inboxStatus(inboxId)).isEqualTo("PENDING");
		assertThat(historyCount()).isZero();
	}

	@Test
	@DisplayName("수신함 완료 UPDATE 실패 시 지급·청구·이력까지 모두 롤백한다")
	void rollsBackEverythingWhenInboxUpdateFails() {
		long inboxId = receive(AMOUNT);

		Map<String, Object> before = payout();

		String triggerName = "fail_inbox_processed_" + UUID.randomUUID().toString().replace("-", "");

		jdbc.execute("""
			CREATE TRIGGER %s
			BEFORE UPDATE ON wonbank_callback_inbox
			FOR EACH ROW
			BEGIN
			    IF NEW.id = %d
			       AND NEW.status = 'PROCESSED' THEN
			        SIGNAL SQLSTATE '45000'
			            SET MESSAGE_TEXT = 'forced-inbox-update-failure';
			    END IF;
			END
			""".formatted(triggerName, inboxId));

		try {
			assertThatThrownBy(() -> processor.process(inboxId)).isInstanceOf(RuntimeException.class)
				.hasStackTraceContaining("forced-inbox-update-failure");

			assertThat(payout()).isEqualTo(before);
			assertThat(claimStatus()).isEqualTo("APPROVED");
			assertThat(inboxStatus(inboxId)).isEqualTo("PENDING");
			assertThat(historyCount()).isZero();
		} finally {
			jdbc.execute("DROP TRIGGER IF EXISTS " + triggerName);
		}

		assertThat(processor.process(inboxId)).isTrue();

		assertCompleted(inboxId);
	}

	@Test
	@DisplayName("콜백과 거래 조회 복구가 동시에 처리돼도 지급과 이력은 한 번만 반영한다")
	void handlesCallbackAndQueryRecoveryConcurrently() throws Exception {
		long inboxId = receive(AMOUNT);

		// 조회 복구가 선점할 수 있도록 기존 선점을 만료시킨다.
		jdbc.update("""
			update insurance_payout
			set lease_until = ?
			where id = ?
			""", NOW, payoutId);

		when(http.get("/api/internal/transactions/claim-payouts/" + payoutId)).thenReturn(
			new WonbankHttpResponse(200, transactionPayload()));

		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<Boolean> callback = executor.submit(() -> {
				await(start);
				return processor.process(inboxId);
			});

			Future<?> recovery = executor.submit(() -> {
				await(start);
				return executions.executeApproved(claimId);
			});

			start.countDown();

			assertThat(callback.get(20, TimeUnit.SECONDS)).isTrue();
			recovery.get(20, TimeUnit.SECONDS);

			assertCompleted(inboxId);

			// 조회에서 성공을 확인하거나 이미 PAID이므로 새 이체는 없어야 한다.
			verify(http, never()).post(anyString(), anyString());
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private long receive(long amount) {
		String eventRef = UUID.randomUUID().toString();

		WonbankTransactionSucceededEvent event = new WonbankTransactionSucceededEvent(1, eventRef,
			"TRANSACTION_SUCCEEDED", NOW.minusSeconds(1).atOffset(ZoneOffset.UTC), "INSURANCE", transactionRef,
			"CLAIM_PAYOUT", "claim-payout:" + payoutId, insurerRef, accountRef, amount, "KRW", "SUCCEEDED",
			NOW.minusSeconds(1).atOffset(ZoneOffset.UTC));

		receivers.receive(eventRef, json.writeValueAsString(event));

		return Objects.requireNonNull(jdbc.queryForObject("""
			select id
			from wonbank_callback_inbox
			where event_ref = ?
			""", Long.class, eventRef));
	}

	private String transactionPayload() {
		ObjectNode body = json.createObjectNode();

		body.put("transactionRef", transactionRef);
		body.put("transactionType", "CLAIM_PAYOUT");
		body.put("businessReference", "claim-payout:" + payoutId);
		body.put("sourceAccountRef", insurerRef);
		body.put("destinationAccountRef", accountRef);
		body.put("amount", AMOUNT);
		body.put("currency", "KRW");
		body.put("status", "SUCCEEDED");
		body.putNull("failureCode");
		body.put("requestedAt", NOW.minusMinutes(1).atOffset(ZoneOffset.UTC).toString());
		body.put("completedAt", NOW.minusSeconds(1).atOffset(ZoneOffset.UTC).toString());

		return json.writeValueAsString(body);
	}

	private void assertCompleted(long inboxId) {
		assertThat(payout().get("status")).isEqualTo("PAID");
		assertThat(claimStatus()).isEqualTo("PAID");
		assertThat(inboxStatus(inboxId)).isEqualTo("PROCESSED");
		assertThat(historyCount()).isEqualTo(1L);
	}

	private Map<String, Object> payout() {
		return jdbc.queryForMap("""
			select *
			from insurance_payout
			where id = ?
			""", payoutId);
	}

	private String claimStatus() {
		return jdbc.queryForObject("""
			select status
			from claim_case
			where id = ?
			""", String.class, claimId);
	}

	private String inboxStatus(long inboxId) {
		return jdbc.queryForObject("""
			select status
			from wonbank_callback_inbox
			where id = ?
			""", String.class, inboxId);
	}

	private long historyCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from claim_history
			where claim_case_id = ?
			  and action = 'PAYMENT_COMPLETED'
			""", Long.class, claimId));
	}

	private void await(CountDownLatch start) throws InterruptedException {
		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 실행 대기 시간 초과");
		}
	}

	private void createFixture() {
		String suffix = UUID.randomUUID().toString();

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name, role, nationality_type
			) values (
			    ?, 'unused-test-hash', '콜백 테스트 회원',
			    'WORKER', 'DOMESTIC'
			)
			""", "callback-worker-" + suffix);

		long adminId = insert("""
			insert into member (
			    login_id, password_hash, name, role, nationality_type
			) values (
			    ?, 'unused-test-hash', '콜백 테스트 관리자',
			    'ADMIN', 'DOMESTIC'
			)
			""", "callback-admin-" + suffix);

		long linkId = insert("""
			insert into platform_link (
			    member_id, platform_worker_id,
			    consent_version, consented_at
			) values (?, ?, 'test-v1', ?)
			""", memberId, memberId, NOW.minusDays(1));

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			) values (?, '콜백 테스트 상품', '테스트 전용', 'ACTIVE')
			""", "callback-" + suffix);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms, eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			) values (
			    ?, 1, ?, '테스트 약관', '{}', '[]',
			    '{}', '{}', '{}', '{}'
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
			""", linkId, memberId, memberId, NOW.minusHours(1), NOW.minusHours(1), NOW, NOW);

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
			    ?, 1, ?, ?, ?, ?, '{}', '{}', 'test-v1',
			    '{"target_index":"R1","score":75,"status":"CALCULATED"}',
			    ?, '콜백 테스트', ?
			)
			""", claimId, eventId, Objects.requireNonNull(stationId), NOW.minusDays(1), NOW, AMOUNT, NOW);

		long bandId = insert("""
			insert into claim_payout_band (
			    product_version_id, work_group_id, target_index,
			    score_from, score_to, amount_krw, rule_version
			) values (
			    ?, 'OPEN_FIELD_HARVEST', 'R1', 0, 100, ?, 'test-v1'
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
				    claim_case_id, approved_assessment_id, amount,
				    status, external_member_id, destination_account_ref,
				    grant_ref, requested_at, lease_token, lease_until
				) values (
				    ?, ?, ?, 'CONFIRMING', ?, ?, ?, ?, ?, ?
				)
				""", claimId, assessmentId, AMOUNT, Long.toString(memberId), accountRef, UUID.randomUUID().toString(),
			NOW.minusMinutes(1), UUID.randomUUID().toString(), NOW.plusMinutes(1));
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