package com.wonday.insurance.assessment;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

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
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.assessment.enabled=false", "insurance.farm.polling.enabled=false",
	"spring.rabbitmq.password=unused-test-password"})
@AutoConfigureMockMvc
@Import(AssessmentApprovalIntegrationTest.TestConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("재계산 중 이전 평가 승인 차단 통합 테스트")
class AssessmentApprovalIntegrationTest {

	private static final String MODEL_VERSION = "FrozenECOD_training_frozen_v1";

	private static final long AMOUNT = 28460L;

	private static final String PASSWORD = "iadmin123";

	private static final String PASSWORD_HASH = "$2a$10$s16T37Lewkav3vXLW.L30u4XJZw3ZxdhwvsjGUt3p7TcA8MBV4xBG";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private WeatherAssessmentJson assessmentJson;

	@Autowired
	private WeatherAssessmentRequestService requests;

	@Autowired
	private WeatherAssessmentResultProcessor processor;

	@Autowired
	private WeatherAssessmentJobRepository jobs;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private long adminId;
	private MockHttpSession adminSession;
	private MockHttpSession anotherAdminSession;

	private long claimId;
	private long oldAssessmentId;
	private long payoutBandId;

	@BeforeEach
	void setUp() throws Exception {
		String suffix = UUID.randomUUID().toString();

		String adminLogin = "approval-admin-" + suffix;
		adminId = account(adminLogin, "ADMIN");
		adminSession = login(adminLogin);

		String anotherAdminLogin = "approval-admin2-" + suffix;
		account(anotherAdminLogin, "ADMIN");
		anotherAdminSession = login(anotherAdminLogin);

		long ownerId = account("approval-worker-" + suffix, "WORKER");

		createClaim(ownerId, suffix);

		// 古い評価だけの時点では、本当に承認可能であることを確認する。
		assertPreviewReady(oldAssessmentId);
	}

	@ParameterizedTest(name = "최신 작업 상태={0}")
	@CsvSource({"REQUESTED, MODEL_CALCULATION_IN_PROGRESS", "PENDING, MODEL_QUALITY_PENDING",
		"FAILED, MODEL_RESULT_NOT_READY", "REJECTED, MODEL_RESULT_NOT_READY"})
	@DisplayName("최신 계산이 진행 중이거나 보류·실패하면 이전 평가로 승인할 수 없다")
	void rejectPreviousAssessment(String latestStatus, String expectedCode) throws Exception {
		String oldBody = approvalBody(oldAssessmentId);

		WeatherAssessmentRequestService.Creation creation = startRecalculation();

		if (!"REQUESTED".equals(latestStatus)) {
			recordResult(creation.response().requestId(), ResultStatus.valueOf(latestStatus));
		}

		mvc.perform(get(detailPath()).session(adminSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.review.ready").value(false))
			.andExpect(jsonPath("$.review.blockedReason").value(expectedCode));

		mvc.perform(post(approvePath()).session(adminSession)
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(oldBody)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(expectedCode));

		assertThat(claimStatus()).isEqualTo("REVIEWING");
		assertThat(approvalCount()).isZero();
		assertThat(assessmentCount()).isEqualTo(1);

		assertThat(jobs.findByRequestId(creation.response().requestId()).orElseThrow().getStatus()).isEqualTo(
			latestStatus);
	}

	@Test
	@DisplayName("새 계산이 완료되면 새 평가로만 승인할 수 있다")
	void approveOnlyLatestCalculatedAssessment() throws Exception {
		String oldBody = approvalBody(oldAssessmentId);

		WeatherAssessmentRequestService.Creation creation = startRecalculation();

		String requestId = creation.response().requestId();

		recordResult(requestId, ResultStatus.CALCULATED);

		long newAssessmentId = Objects.requireNonNull(jobs.findByRequestId(requestId).orElseThrow().getAssessmentId());

		assertThat(newAssessmentId).isNotEqualTo(oldAssessmentId);
		assertThat(assessmentCount()).isEqualTo(2);

		assertPreviewReady(newAssessmentId);

		// 古い画面から送った承認要求は、新評価の完了後も拒否する。
		mvc.perform(post(approvePath()).session(adminSession)
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(oldBody))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("APPROVAL_RESULT_CHANGED"));

		mvc.perform(post(approvePath()).session(adminSession)
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(newAssessmentId))).andExpect(status().isNoContent());

		assertThat(claimStatus()).isEqualTo("APPROVED");
		assertThat(approvalCount()).isEqualTo(1);

		Long approvedAssessmentId = jdbc.queryForObject("""
			select assessment_id
			from claim_approval
			where claim_case_id = ?
			""", Long.class, claimId);

		assertThat(approvedAssessmentId).isEqualTo(newAssessmentId);
	}

	@Test
	@DisplayName("MQ 재계산이 없는 기존 평가는 승인할 수 있다")
	void preserveLegacyApproval() throws Exception {
		mvc.perform(post(approvePath()).session(adminSession)
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(oldAssessmentId))).andExpect(status().isNoContent());

		assertThat(claimStatus()).isEqualTo("APPROVED");
		assertThat(approvalCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("재계산 등록 커밋을 기다린 승인도 최신 요청을 확인해 거절한다")
	void approvalWaitsForRequestCommitAndRejectsOldAssessment() throws Exception {

		String oldBody = approvalBody(oldAssessmentId);

		CountDownLatch requestRegistered = new CountDownLatch(1);
		CountDownLatch releaseRequest = new CountDownLatch(1);
		CountDownLatch approvalStarted = new CountDownLatch(1);

		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<WeatherAssessmentRequestService.Creation> request = executor.submit(() -> {
				TransactionTemplate transaction = new TransactionTemplate(transactionManager);

				transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

				return transaction.execute(transactionStatus -> {
					WeatherAssessmentRequestService.Creation created = startRecalculation();

					// この外側のトランザクションが終わるまで
					// 要求生成サービスで取得した請求ロックを維持する。
					requestRegistered.countDown();

					try {
						if (!releaseRequest.await(15, TimeUnit.SECONDS)) {
							throw new IllegalStateException("요청 등록 트랜잭션 대기 시간 초과");
						}
					} catch (InterruptedException exception) {
						Thread.currentThread().interrupt();
						throw new IllegalStateException(exception);
					}

					return created;
				});
			});

			assertThat(requestRegistered.await(10, TimeUnit.SECONDS)).isTrue();

			// 관리자 행 잠금이 아니라 청구 잠금을 기다리도록
			// 계산 요청자와 다른 관리자로 승인한다.
			Future<Integer> approval = executor.submit(() -> {
				approvalStarted.countDown();

				return mvc.perform(post(approvePath()).session(anotherAdminSession)
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(oldBody))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("MODEL_CALCULATION_IN_PROGRESS"))
					.andReturn()
					.getResponse()
					.getStatus();
			});

			assertThat(approvalStarted.await(10, TimeUnit.SECONDS)).isTrue();

			assertThatThrownBy(() -> approval.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

			releaseRequest.countDown();

			assertThat(request.get(20, TimeUnit.SECONDS)).isNotNull();

			assertThat(approval.get(20, TimeUnit.SECONDS)).isEqualTo(409);

			assertThat(claimStatus()).isEqualTo("REVIEWING");
			assertThat(approvalCount()).isZero();
			assertThat(assessmentCount()).isEqualTo(1);
		} finally {
			releaseRequest.countDown();
			executor.shutdownNow();

			assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
	}

	private WeatherAssessmentRequestService.Creation startRecalculation() {
		return requests.create(adminId, claimId, UUID.randomUUID().toString());
	}

	private void recordResult(String requestId, ResultStatus status) {
		boolean calculated = status == ResultStatus.CALCULATED;

		ObjectNode body = objectMapper.createObjectNode();

		body.put("request_id", requestId);
		body.put("claim_case_id", claimId);
		body.put("target_index", "R1");
		body.put("status", status.name());

		if (calculated) {
			body.put("score", 80);
			body.putNull("reason");
		} else {
			body.putNull("score");

			String reason = switch (status) {
				case PENDING -> "INSUFFICIENT_WEATHER";
				case FAILED -> "INTERNAL_ERROR";
				case REJECTED -> "INVALID_WORK";
				default -> throw new IllegalArgumentException();
			};

			body.put("reason", reason);
		}

		ObjectNode components = body.putObject("component_scores");

		if (calculated) {
			components.put("S_R", 60);
			components.put("S_W", 80);
			components.put("S_AI1", 90);
		} else {
			components.putNull("S_R");
			components.putNull("S_W");
			components.putNull("S_AI1");
		}

		ObjectNode quality = body.putObject("data_quality");
		quality.putArray("missing_features");
		quality.putNull("hold_reason");
		quality.put("work_expected_intervals", 54);
		quality.put("work_rain_valid_intervals", calculated ? 54 : 0);
		quality.put("prior_rain_valid_intervals", calculated ? 144 : 0);
		quality.put("work_wind_valid_intervals", calculated ? 54 : 0);
		quality.put("work_temperature_valid_intervals", 0);
		quality.put("work_humidity_valid_intervals", 0);
		quality.put("work_heat_valid_intervals", 0);

		if (!calculated) {
			quality.putArray("missing_features").add("work_rain_mm");
			quality.put("hold_reason", "INSUFFICIENT_WEATHER");
		}

		ObjectNode reference = body.putObject("model_reference");
		reference.put("algorithm", MODEL_VERSION);
		reference.put("model_manifest_sha256", "a".repeat(64));
		reference.put("weights_sha256", "b".repeat(64));
		reference.put("threshold_reference_version", "test-model-v1");
		reference.put("decision_policy_version", "test-decision-v1");

		WeatherAssessmentResult result = objectMapper.readerFor(WeatherAssessmentResult.class).readValue(body);

		String payload = assessmentJson.encode(body);

		processor.process(
			new ReceivedWeatherAssessmentResult(result, body, payload, assessmentJson.fingerprint(payload)));
	}

	private void assertPreviewReady(long assessmentId) throws Exception {

		mvc.perform(get(detailPath()).session(adminSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.review.ready").value(true))
			.andExpect(jsonPath("$.review.assessmentId").value(assessmentId));
	}

	private String approvalBody(long assessmentId) {
		LocalDateTime updatedAt = Objects.requireNonNull(jdbc.queryForObject("""
			select updated_at
			from claim_case
			where id = ?
			""", LocalDateTime.class, claimId));

		String expectedUpdatedAt = updatedAt.atOffset(ZoneOffset.UTC)
			.withOffsetSameInstant(ZoneOffset.ofHours(9))
			.toString();

		return objectMapper.writeValueAsString(
			Map.of("reason", "Approval regression test", "expectedUpdatedAt", expectedUpdatedAt, "assessmentId",
				assessmentId, "payoutBandId", payoutBandId, "expectedAmount", AMOUNT, "expectedRuleVersion",
				"test-band-v1"));
	}

	private String detailPath() {
		return "/api/admin/claims/" + claimId;
	}

	private String approvePath() {
		return detailPath() + "/approve";
	}

	private String claimStatus() {
		return jdbc.queryForObject("""
			select status from claim_case where id = ?
			""", String.class, claimId);
	}

	private long approvalCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*) from claim_approval where claim_case_id = ?
			""", Long.class, claimId));
	}

	private long assessmentCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*) from risk_assessment where claim_case_id = ?
			""", Long.class, claimId));
	}

	private long account(String loginId, String role) {
		return insert("""
			insert into member (
				login_id, password_hash, name, role, nationality_type
			) values (?, ?, 'Approval Test Member', ?, 'DOMESTIC')
			""", loginId, PASSWORD_HASH, role);
	}

	private MockHttpSession login(String loginId) throws Exception {
		return Objects.requireNonNull((MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(loginId, PASSWORD)))
			.andExpect(status().isNoContent())
			.andReturn()
			.getRequest()
			.getSession(false));
	}

	private void createClaim(long ownerId, String suffix) {
		long linkId = insert("""
			insert into platform_link (
				member_id, platform_worker_id,
				consent_version, consented_at
			) values (?, ?, 'test-v1', '2026-06-01 00:00:00')
			""", ownerId, ownerId);

		long productId = insert("""
			insert into insurance_product (
				product_code, name, description, status
			) values (?, 'Approval Test Product', 'Test only', 'ACTIVE')
			""", "approval-" + suffix);

		long versionId = insert("""
			insert into product_version (
				product_id, version_no, sales_start_at,
				terms_text, premium_terms,
				eligible_work_groups_json, station_selection_rule,
				window_rule, index_rules_json, payout_rules_json
			) values (
				?, 1, '2026-06-01 00:00:00',
				'Test terms', '{}', '[]', '{}', '{}', '{}', '{}'
			)
			""", productId);

		long contractId = insert("""
			insert into insurance_contract (
				member_id, product_version_id, terms_accepted,
				accepted_at, coverage_from, coverage_to, status
			) values (
				?, ?, true, '2026-06-01 00:00:00',
				'2026-06-01 00:00:00', '2027-06-01 00:00:00', 'ACTIVE'
			)
			""", ownerId, versionId);

		Map<String, Object> station = jdbc.queryForMap("""
			select id, latitude, longitude
			from weather_station
			where provider = 'RDA' and station_code = '486803A001'
			""");

		long stationId = ((Number)station.get("id")).longValue();

		ObjectNode work = objectMapper.createObjectNode();
		work.put("assignmentId", ownerId);
		work.put("workerId", ownerId);
		work.put("confirmedAt", "2026-12-02T09:00:00+09:00");
		work.put("agreedWorkDate", "2026-12-04");
		work.put("agreedTimeZone", "Asia/Seoul");
		work.put("agreedWorkLocation", "Test farm");
		work.put("agreedCropCode", "CABBAGE");
		work.put("agreedWorkTypeCode", "HARVEST");
		work.put("agreedWorkGroupId", "OPEN_FIELD_HARVEST");
		work.put("agreedStartAt", "2026-12-04T08:00:00+09:00");
		work.put("agreedEndAt", "2026-12-04T17:00:00+09:00");
		work.putNull("agreedBreakStartAt");
		work.putNull("agreedBreakEndAt");
		work.put("agreedDailyWage", 142300);
		work.put("agreedLatitude", ((Number)station.get("latitude")).doubleValue());
		work.put("agreedLongitude", ((Number)station.get("longitude")).doubleValue());

		ObjectNode event = objectMapper.createObjectNode();
		event.put("assignmentId", ownerId);
		event.put("changeType", "CANCELLED");
		event.put("reasonCode", "WEATHER");
		event.put("weatherReasonCode", "RAIN");
		event.put("effectiveAt", "2026-12-04T07:00:00+09:00");

		String snapshot = objectMapper.writeValueAsString(work);

		long eventId = insert("""
			insert into platform_work_event (
				platform_link_id, source_change_id, source_version,
				platform_assignment_id, event_type, reason_code,
				occurred_at, source_updated_at, received_at,
				intake_next_attempt_at, source_payload, work_snapshot
			) values (
				?, ?, '1', ?, 'CANCELLED', 'WEATHER',
				'2026-12-03 22:00:00', '2026-12-03 22:00:00',
				'2026-12-05 00:00:00', '2026-12-05 00:00:00', ?, ?
			)
			""", linkId, ownerId, ownerId, objectMapper.writeValueAsString(event), snapshot);

		claimId = insert("""
			insert into claim_case (
				contract_id, platform_assignment_id, trigger_event_id,
				opened_via, work_snapshot, status, opened_at, updated_at
			) values (
				?, ?, ?, 'AUTO', ?, 'REVIEWING',
				'2026-12-05 00:00:00', '2026-12-05 00:00:00'
			)
			""", contractId, ownerId, eventId, snapshot);

		jdbc.update("""
			insert into claim_weather_station (
				claim_case_id, station_id, distance_meters,
				selection_rule, selected_at
			) values (?, ?, 0, 'test-v1', '2026-12-05 00:00:00')
			""", claimId, stationId);

		oldAssessmentId = insert("""
			insert into risk_assessment (
				claim_case_id, revision_no, work_event_id, station_id,
				window_start_at, window_end_at,
				weather_features_json, data_quality_json,
				rule_version, index_results_json,
				calculated_amount, decision_reason, calculated_at
			) values (
				?, 1, ?, ?,
				'2026-12-02 23:00:00', '2026-12-04 08:00:00',
				'{}', '{}', 'legacy-test',
				'{"target_index":"R1","score":75,"status":"CALCULATED"}',
				null, 'Legacy test assessment', '2026-12-05 00:00:00'
			)
			""", claimId, eventId, stationId);

		payoutBandId = insert("""
			insert into claim_payout_band (
				product_version_id, work_group_id, target_index,
				score_from, score_to, amount_krw, rule_version
			) values (
				?, 'OPEN_FIELD_HARVEST', 'R1',
				0, 100, ?, 'test-band-v1'
			)
			""", versionId, AMOUNT);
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
	static class TestConfig {

		@Bean
		WeatherAssessmentRequestService approvalTestRequests(MemberAccessService members,
			WeatherAssessmentClaimReader claimReader, WeatherAssessmentRequestFactory requestFactory,
			WeatherAssessmentJobRepository jobs, WeatherAssessmentOutboxRepository events, WeatherAssessmentJson json,
			Clock clock) {
			return new WeatherAssessmentRequestService(members, claimReader, requestFactory, jobs, events, json, clock,
				MODEL_VERSION);
		}

		@Bean
		WeatherAssessmentResultProcessor approvalTestProcessor(WeatherAssessmentJobRepository jobs,
			WeatherRiskAssessmentRepository assessments, WeatherAssessmentClaimReader claimReader,
			WeatherAssessmentResultValidator validator, WeatherAssessmentJson json, ObjectMapper objectMapper,
			EntityManager entityManager, Clock clock) {
			return new WeatherAssessmentResultProcessor(jobs, assessments, claimReader, validator, json, objectMapper,
				entityManager, clock);
		}
	}
}