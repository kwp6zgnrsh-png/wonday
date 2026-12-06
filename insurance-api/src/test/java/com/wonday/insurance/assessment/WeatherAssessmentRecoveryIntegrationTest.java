package com.wonday.insurance.assessment;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.wonday.insurance.assessment.WeatherAssessmentRecoveryFixtures.Fixture;
import com.wonday.insurance.assessment.WeatherAssessmentRequestService.Creation;
import com.wonday.insurance.assessment.WeatherAssessmentResultProcessor.ProcessingOutcome;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.assessment.enabled=false", "insurance.farm.polling.enabled=false",
	"spring.rabbitmq.password=unused-test-password"})
@AutoConfigureMockMvc
@Import(WeatherAssessmentRecoveryIntegrationTest.TestConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("기상 계산 작업 관리자 종료 및 재계산 복구 통합 테스트")
class WeatherAssessmentRecoveryIntegrationTest {

	private static final String MODEL_VERSION = "FrozenECOD_training_frozen_v1";

	private static final String REASON = "DB 장애와 결과 DLQ 이동을 확인하여 재계산을 위해 종료";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private WeatherAssessmentJson json;

	@Autowired
	private WeatherAssessmentRequestService requests;

	@Autowired
	private WeatherAssessmentResultProcessor processor;

	@Autowired
	private WeatherAssessmentJobRepository jobs;

	private Fixture fixture;
	private MockHttpSession adminSession;
	private MockHttpSession workerSession;
	private String originalRequestId;

	@BeforeEach
	void setUp() throws Exception {
		fixture = new WeatherAssessmentRecoveryFixtures(jdbc, objectMapper).create();

		adminSession = login(fixture.adminLogin());
		workerSession = login(fixture.workerLogin());

		originalRequestId = UUID.randomUUID().toString();

		requests.create(fixture.adminId(), fixture.claimId(), originalRequestId);
	}

	@Test
	@DisplayName("관리자는 대기 작업을 종료하고 관리자와 사유 및 시각을 저장한다")
	void administratorCancelsRequestedJob() throws Exception {
		MvcResult result = cancel(REASON);

		assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");

		WeatherAssessmentJob job = job(originalRequestId);

		assertThat(job.getStatus()).isEqualTo(WeatherAssessmentJob.CANCELLED);
		assertThat(job.getCancelledByMemberId()).isEqualTo(fixture.adminId());
		assertThat(job.getCancellationReason()).isEqualTo(REASON);
		assertThat(job.getCancelledAt()).isNotNull();
		assertThat(job.getCompletedAt()).isEqualTo(job.getCancelledAt());
		assertThat(job.getErrorCode()).isEqualTo("ADMIN_CANCELLED");

		assertThat(job.getAssessmentId()).isNull();
		assertThat(job.hasResult()).isFalse();
		assertThat(assessmentCount()).isZero();
	}

	@Test
	@DisplayName("같은 사유의 종료 재시도는 최초 종료 응답과 이력을 유지한다")
	void repeatedCancellationKeepsOriginalAudit() throws Exception {
		MvcResult first = cancel(REASON);

		WeatherAssessmentJob firstJob = job(originalRequestId);

		MvcResult second = cancel(REASON);

		assertThat(responseJson(second)).isEqualTo(responseJson(first));

		WeatherAssessmentJob secondJob = job(originalRequestId);

		assertThat(secondJob.getCancelledByMemberId()).isEqualTo(firstJob.getCancelledByMemberId());
		assertThat(secondJob.getCancelledAt()).isEqualTo(firstJob.getCancelledAt());
		assertThat(secondJob.getCancellationReason()).isEqualTo(REASON);

		assertThat(jobCount()).isEqualTo(1);
		assertThat(eventCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("다른 사유로 종료를 재요청하면 최초 이력을 변경하지 않고 409를 반환한다")
	void rejectsDifferentCancellationReason() throws Exception {
		cancel(REASON);

		mvc.perform(post(cancelPath()).session(adminSession)
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(reasonBody("다른 종료 사유")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ASSESSMENT_CANCELLATION_REASON_CONFLICT"));

		assertThat(job(originalRequestId).getCancellationReason()).isEqualTo(REASON);
	}

	@ParameterizedTest(name = "이전 결과가 새 결과보다 먼저 도착={0}")
	@ValueSource(booleans = {true, false})
	@DisplayName("종료 후 새 계산이 가능하고 이전 결과는 도착 순서와 관계없이 평가를 덮어쓰지 않는다")
	void lateResultDoesNotOverwriteReplacement(boolean oldResultArrivesFirst) throws Exception {
		cancel(REASON);

		String newRequestId = UUID.randomUUID().toString();

		Creation replacement = requests.create(fixture.adminId(), fixture.claimId(), newRequestId);

		assertThat(replacement.created()).isTrue();

		ReceivedWeatherAssessmentResult oldResult = calculated(originalRequestId, 70);

		ReceivedWeatherAssessmentResult newResult = calculated(newRequestId, 80);

		if (oldResultArrivesFirst) {
			assertThat(processor.process(oldResult)).isEqualTo(ProcessingOutcome.IGNORED);

			assertThat(assessmentCount()).isZero();

			assertThat(job(newRequestId).getStatus()).isEqualTo(WeatherAssessmentJob.REQUESTED);
		}

		assertThat(processor.process(newResult)).isEqualTo(ProcessingOutcome.APPLIED);

		Long newAssessmentId = job(newRequestId).getAssessmentId();

		assertThat(newAssessmentId).isNotNull();
		assertThat(assessmentCount()).isEqualTo(1);

		if (!oldResultArrivesFirst) {
			assertThat(processor.process(oldResult)).isEqualTo(ProcessingOutcome.IGNORED);
		}

		// 同一 결과의 재전달도 평가를 추가하지 않아야 한다.
		assertThat(processor.process(oldResult)).isEqualTo(ProcessingOutcome.DUPLICATE);

		assertThat(processor.process(newResult)).isEqualTo(ProcessingOutcome.DUPLICATE);

		WeatherAssessmentJob oldJob = job(originalRequestId);

		assertThat(oldJob.getStatus()).isEqualTo(WeatherAssessmentJob.CANCELLED);
		assertThat(oldJob.getAssessmentId()).isNull();
		assertThat(oldJob.getResultFingerprint()).isEqualTo(oldResult.fingerprint());
		assertThat(oldJob.getResultReceivedAt()).isNotNull();
		assertThat(oldJob.getErrorCode()).isEqualTo("ADMIN_CANCELLED");
		assertThat(oldJob.getCancellationReason()).isEqualTo(REASON);
		assertThat(oldJob.getCompletedAt()).isEqualTo(oldJob.getCancelledAt());

		WeatherAssessmentJob newJob = job(newRequestId);

		assertThat(newJob.getStatus()).isEqualTo("CALCULATED");
		assertThat(newJob.getAssessmentId()).isEqualTo(newAssessmentId);
		assertThat(newJob.getResultFingerprint()).isEqualTo(newResult.fingerprint());

		assertThat(assessmentCount()).isEqualTo(1);
		assertThat(jobCount()).isEqualTo(2);
		assertThat(eventCount()).isEqualTo(2);

		String storedResult = jdbc.queryForObject("""
			select index_results_json
			from risk_assessment
			where id = ?
			""", String.class, newAssessmentId);

		assertThat(objectMapper.readTree(storedResult).get("request_id").asString()).isEqualTo(newRequestId);

		// 기존 키는 새 작업이 아니라 종료된 원래 작업을 반환한다.
		Creation replay = requests.create(fixture.adminId(), fixture.claimId(), originalRequestId);

		assertThat(replay.created()).isFalse();
		assertThat(replay.response().status()).isEqualTo("CANCELLED");
	}

	@Test
	@DisplayName("결과가 먼저 반영된 작업은 관리자 종료로 변경하지 않는다")
	void rejectsCancellationAfterResultIsApplied() throws Exception {
		assertThat(processor.process(calculated(originalRequestId, 75))).isEqualTo(ProcessingOutcome.APPLIED);

		Long assessmentId = job(originalRequestId).getAssessmentId();

		mvc.perform(post(cancelPath()).session(adminSession)
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(reasonBody(REASON)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ASSESSMENT_NOT_CANCELLABLE"));

		WeatherAssessmentJob unchanged = job(originalRequestId);

		assertThat(unchanged.getStatus()).isEqualTo("CALCULATED");
		assertThat(unchanged.getAssessmentId()).isEqualTo(assessmentId);
		assertThat(unchanged.getCancelledAt()).isNull();
		assertThat(assessmentCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("근로자는 계산 작업을 종료할 수 없다")
	void rejectsWorker() throws Exception {
		mvc.perform(post(cancelPath()).session(workerSession)
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(reasonBody(REASON))).andExpect(status().isForbidden());

		assertRequested();
	}

	@Test
	@DisplayName("로그인하지 않은 요청은 유효한 CSRF가 있어도 401을 반환한다")
	void rejectsAnonymous() throws Exception {
		mvc.perform(post(cancelPath()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(reasonBody(REASON)))
			.andExpect(status().isUnauthorized());

		assertRequested();
	}

	@Test
	@DisplayName("관리자 요청도 CSRF 토큰이 없으면 종료하지 않는다")
	void rejectsMissingCsrf() throws Exception {
		mvc.perform(post(cancelPath()).session(adminSession)
			.contentType(MediaType.APPLICATION_JSON)
			.content(reasonBody(REASON))).andExpect(status().isForbidden());

		assertRequested();
	}

	@Test
	@DisplayName("로그인 후 관리자 권한이 해제되면 기존 세션으로 종료할 수 없다")
	void rechecksAdministratorRole() throws Exception {
		jdbc.update("update member set role = 'WORKER' where id = ?", fixture.adminId());

		mvc.perform(post(cancelPath()).session(adminSession)
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(reasonBody(REASON))).andExpect(status().isForbidden());

		assertRequested();
	}

	@ParameterizedTest(name = "잘못된 본문={0}")
	@ValueSource(strings = {"{}", "{\"reason\":null}", "{\"reason\":\"\"}", "{\"reason\":\"   \"}", "{"})
	@DisplayName("종료 사유가 없거나 JSON이 잘못되면 400을 반환한다")
	void rejectsInvalidBody(String body) throws Exception {
		mvc.perform(
				post(cancelPath()).session(adminSession).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_ASSESSMENT_REQUEST_BODY"));

		assertRequested();
	}

	private MvcResult cancel(String reason) throws Exception {
		return mvc.perform(post(cancelPath()).session(adminSession)
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(reasonBody(reason)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CANCELLED"))
			.andExpect(jsonPath("$.errorCode").value("ADMIN_CANCELLED"))
			.andReturn();
	}

	private String reasonBody(String reason) {
		ObjectNode body = objectMapper.createObjectNode();
		body.put("reason", reason);
		return objectMapper.writeValueAsString(body);
	}

	private String cancelPath() {
		return "/api/admin/assessment-requests/" + originalRequestId + "/cancel";
	}

	private void assertRequested() {
		WeatherAssessmentJob job = job(originalRequestId);

		assertThat(job.getStatus()).isEqualTo("REQUESTED");
		assertThat(job.getCancelledAt()).isNull();
		assertThat(job.getCancelledByMemberId()).isNull();
	}

	private WeatherAssessmentJob job(String requestId) {
		return jobs.findByRequestId(requestId).orElseThrow();
	}

	private JsonNode responseJson(MvcResult result) throws Exception {
		return objectMapper.readTree(result.getResponse().getContentAsString());
	}

	private MockHttpSession login(String loginId) throws Exception {
		return Objects.requireNonNull((MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(loginId, WeatherAssessmentRecoveryFixtures.PASSWORD)))
			.andExpect(status().isNoContent())
			.andReturn()
			.getRequest()
			.getSession(false));
	}

	private long assessmentCount() {
		return count("""
			select count(*)
			from risk_assessment
			where claim_case_id = ?
			""");
	}

	private long jobCount() {
		return count("""
			select count(*)
			from ai_analysis_job
			where claim_case_id = ?
			""");
	}

	private long eventCount() {
		return count("""
			select count(*)
			from outbox_event event
			join ai_analysis_job job on job.id = event.job_id
			where job.claim_case_id = ?
			""");
	}

	private long count(String sql) {
		return Objects.requireNonNull(jdbc.queryForObject(sql, Long.class, fixture.claimId()));
	}

	private ReceivedWeatherAssessmentResult calculated(String requestId, int score) {
		ObjectNode body = objectMapper.createObjectNode();

		body.put("request_id", requestId);
		body.put("claim_case_id", fixture.claimId());
		body.put("target_index", "R1");
		body.put("status", "CALCULATED");
		body.put("score", score);
		body.putNull("reason");

		ObjectNode components = body.putObject("component_scores");

		components.put("S_R", 60);
		components.put("S_W", 80);
		components.put("S_AI1", 90);

		ObjectNode quality = body.putObject("data_quality");

		quality.putArray("missing_features");
		quality.putNull("hold_reason");
		quality.put("work_expected_intervals", 54);
		quality.put("work_rain_valid_intervals", 54);
		quality.put("prior_rain_valid_intervals", 144);
		quality.put("work_wind_valid_intervals", 54);
		quality.put("work_temperature_valid_intervals", 0);
		quality.put("work_humidity_valid_intervals", 0);
		quality.put("work_heat_valid_intervals", 0);

		ObjectNode reference = body.putObject("model_reference");

		reference.put("algorithm", MODEL_VERSION);
		reference.put("model_manifest_sha256", "a".repeat(64));
		reference.put("weights_sha256", "b".repeat(64));
		reference.put("threshold_reference_version", "recovery-test-v1");
		reference.put("decision_policy_version", "recovery-test-v1");

		WeatherAssessmentResult result = objectMapper.readerFor(WeatherAssessmentResult.class).readValue(body);

		String payload = json.encode(body);

		return new ReceivedWeatherAssessmentResult(result, body, payload, json.fingerprint(payload));
	}

	/* kwp6zgnrsh */
	@TestConfiguration(proxyBeanMethods = false)
	static class TestConfig {

		@Bean
		WeatherAssessmentRequestService recoveryTestRequests(MemberAccessService members,
			WeatherAssessmentClaimReader claimReader, WeatherAssessmentRequestFactory requestFactory,
			WeatherAssessmentJobRepository jobs, WeatherAssessmentOutboxRepository events, WeatherAssessmentJson json,
			Clock clock) {
			return new WeatherAssessmentRequestService(members, claimReader, requestFactory, jobs, events, json, clock,
				MODEL_VERSION);
		}

		@Bean
		WeatherAssessmentResultProcessor recoveryTestProcessor(WeatherAssessmentJobRepository jobs,
			WeatherRiskAssessmentRepository assessments, WeatherAssessmentClaimReader claimReader,
			WeatherAssessmentResultValidator validator, WeatherAssessmentJson json, ObjectMapper objectMapper,
			EntityManager entityManager, Clock clock) {
			return new WeatherAssessmentResultProcessor(jobs, assessments, claimReader, validator, json, objectMapper,
				entityManager, clock);
		}

		@Bean
		WeatherAssessmentAdminApi recoveryTestApi(WeatherAssessmentCancellationService cancellations) {
			// 이번 테스트에서 호출하지 않는 생성·조회 경로만 mock 처리한다.
			return new WeatherAssessmentAdminApi(mock(WeatherAssessmentRequestFacade.class),
				mock(WeatherAssessmentJobQueryService.class), cancellations);
		}
	}
}