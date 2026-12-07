package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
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
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ModelReference;
import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;
import com.wonday.insurance.assessment.WeatherAssessmentResultProcessor.ProcessingOutcome;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
@Tag("integration")
@DataJpaTest(properties = {"insurance.assessment.enabled=false", "spring.jpa.hibernate.ddl-auto=validate"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({WeatherAssessmentClaimReader.class, WeatherAssessmentResultValidator.class, WeatherAssessmentJson.class,
	WeatherAssessmentResultProcessorIntegrationTest.TestConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("기상 계산 결과 저장 MySQL 통합 테스트")
class WeatherAssessmentResultProcessorIntegrationTest {

	private static final String MODEL_VERSION = "FrozenECOD_training_frozen_v1";

	private static final Instant NOW = Instant.parse("2026-12-05T09:00:00Z");

	@Autowired
	private WeatherAssessmentResultProcessor processor;

	@Autowired
	private WeatherAssessmentJson json;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoSpyBean
	private WeatherAssessmentJobRepository jobs;

	@MockitoSpyBean
	private WeatherAssessmentResultValidator validator;

	private long claimId;
	private String stationCode;
	private String requestId;

	@BeforeEach
	void setUp() {
		createClaim();

		requestId = UUID.randomUUID().toString();

		String payload = requestPayload();

		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		transaction.executeWithoutResult(status -> {
			WeatherAssessmentJob job = WeatherAssessmentJob.requested(claimId, requestId, MODEL_VERSION, TargetIndex.R1,
				payload, json.fingerprint(payload), LocalDateTime.of(2026, 12, 5, 8, 0));

			jobs.saveAndFlush(job);
		});
	}

	@Test
	@DisplayName("정상 결과는 평가와 작업 완료 정보를 함께 커밋한다")
	void commitAssessmentAndJobTogether() {
		ReceivedWeatherAssessmentResult received = result("75");

		ProcessingOutcome outcome = processor.process(received);

		assertThat(outcome).isEqualTo(ProcessingOutcome.APPLIED);
		assertThat(assessmentCount()).isEqualTo(1);

		Map<String, Object> job = storedJob();

		assertThat(job.get("status")).isEqualTo("CALCULATED");
		assertThat(job.get("assessment_id")).isNotNull();

		assertThat(job.get("result_fingerprint")).isEqualTo(received.fingerprint());

		assertThat(job.get("result_received_at")).isNotNull();
		assertThat(job.get("completed_at")).isNotNull();

		long assessmentId = ((Number)job.get("assessment_id")).longValue();

		Map<String, Object> assessment = jdbc.queryForMap("""
			select *
			from risk_assessment
			where id = ?
			""", assessmentId);

		assertThat(((Number)assessment.get("claim_case_id")).longValue()).isEqualTo(claimId);

		assertThat(((Number)assessment.get("revision_no")).intValue()).isEqualTo(1);

		assertThat(assessment.get("calculated_amount")).isNull();

		assertThat(assessment.get("rule_version")).isEqualTo("threshold-v1");
	}

	@Test
	@DisplayName("동일 결과 재수신은 기존 평가와 완료 정보를 유지한다")
	void replayDoesNotCreateAnotherAssessment() {
		ReceivedWeatherAssessmentResult received = result("75");

		assertThat(processor.process(received)).isEqualTo(ProcessingOutcome.APPLIED);

		Map<String, Object> before = storedJob();

		assertThat(processor.process(received)).isEqualTo(ProcessingOutcome.DUPLICATE);

		assertThat(assessmentCount()).isEqualTo(1);
		assertThat(storedJob()).isEqualTo(before);
	}

	@Test
	@DisplayName("충돌 결과는 기존 평가와 작업 결과를 변경하지 않는다")
	void conflictingResultPreservesCommittedData() {
		processor.process(result("75"));

		Map<String, Object> before = storedJob();

		assertThatThrownBy(() -> processor.process(result("80"))).isInstanceOfSatisfying(
			WeatherAssessmentResultException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo("ASSESSMENT_RESULT_CONFLICT"));

		assertThat(assessmentCount()).isEqualTo(1);
		assertThat(storedJob()).isEqualTo(before);
	}

	@Test
	@DisplayName("평가 INSERT 이후 오류가 나면 평가와 작업 변경을 모두 롤백한다")
	void rollbackAssessmentAndJobWhenFinalFlushFails() {
		// 평가의 saveAndFlush가 끝나고 job.complete까지 실행된 뒤,
		// 마지막 작업 flush에서 오류를 발생시킨다.
		doThrow(new DataAccessResourceFailureException("테스트용 최종 저장 실패")).when(jobs).flush();

		assertThatThrownBy(() -> processor.process(result("75"))).isInstanceOf(
			DataAccessResourceFailureException.class);

		assertThat(assessmentCount()).isZero();

		Map<String, Object> job = storedJob();

		assertThat(job.get("status")).isEqualTo("REQUESTED");
		assertThat(job.get("assessment_id")).isNull();
		assertThat(job.get("result_payload_json")).isNull();
		assertThat(job.get("result_fingerprint")).isNull();
		assertThat(job.get("result_received_at")).isNull();
		assertThat(job.get("completed_at")).isNull();
	}

	@Test
	@DisplayName("동일 결과가 동시에 도착해도 평가를 한 번만 저장한다")
	void concurrentIdenticalResultsCreateOneAssessment() throws Exception {

		ReceivedWeatherAssessmentResult received = result("75");

		CountDownLatch firstLocked = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);
		CountDownLatch secondStarted = new CountDownLatch(1);

		AtomicBoolean first = new AtomicBoolean(true);

		doAnswer(invocation -> {
			invocation.callRealMethod();

			// Validator 호출 시점에는 청구와 작업 잠금을 얻은 상태다.
			if (first.compareAndSet(true, false)) {
				firstLocked.countDown();

				if (!releaseFirst.await(15, TimeUnit.SECONDS)) {
					throw new IllegalStateException("첫 번째 결과 처리의 대기 시간이 초과됐습니다.");
				}
			}

			return null;
		}).when(validator).validate(any(WeatherAssessmentJob.class), any(ReceivedWeatherAssessmentResult.class));

		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<ProcessingOutcome> firstResult = executor.submit(() -> processor.process(received));

			assertThat(firstLocked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<ProcessingOutcome> secondResult = executor.submit(() -> {
				secondStarted.countDown();
				return processor.process(received);
			});

			assertThat(secondStarted.await(10, TimeUnit.SECONDS)).isTrue();

			assertThatThrownBy(() -> secondResult.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

			releaseFirst.countDown();

			ProcessingOutcome firstOutcome = firstResult.get(20, TimeUnit.SECONDS);

			ProcessingOutcome secondOutcome = secondResult.get(20, TimeUnit.SECONDS);

			assertThat(firstOutcome).isEqualTo(ProcessingOutcome.APPLIED);

			assertThat(secondOutcome).isEqualTo(ProcessingOutcome.DUPLICATE);

			assertThat(assessmentCount()).isEqualTo(1);

			assertThat(storedJob().get("status")).isEqualTo("CALCULATED");
		} finally {
			releaseFirst.countDown();
			executor.shutdownNow();

			assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
	}

	private Map<String, Object> storedJob() {
		return jdbc.queryForMap("""
			select *
			from ai_analysis_job
			where request_id = ?
			""", requestId);
	}

	private long assessmentCount() {
		Long count = jdbc.queryForObject("""
			select count(*)
			from risk_assessment
			where claim_case_id = ?
			""", Long.class, claimId);

		return Objects.requireNonNull(count);
	}

	private ReceivedWeatherAssessmentResult result(String score) {
		ObjectNode components = objectMapper.createObjectNode();
		components.put("S_R", 60);
		components.put("S_W", 80);
		components.put("S_AI1", 90);

		ObjectNode quality = objectMapper.createObjectNode();
		quality.putArray("missing_features");
		quality.putNull("hold_reason");
		quality.put("work_expected_intervals", 54);
		quality.put("work_rain_valid_intervals", 54);
		quality.put("prior_rain_valid_intervals", 144);
		quality.put("work_wind_valid_intervals", 54);
		quality.put("work_temperature_valid_intervals", 0);
		quality.put("work_humidity_valid_intervals", 0);
		quality.put("work_heat_valid_intervals", 0);

		WeatherAssessmentResult result = new WeatherAssessmentResult(requestId, claimId, TargetIndex.R1,
			new BigDecimal(score), ResultStatus.CALCULATED, null, components, quality,
			new ModelReference(MODEL_VERSION, "a".repeat(64), "b".repeat(64), "threshold-v1", "decision-v1"));

		String payload = json.encode(result);

		return new ReceivedWeatherAssessmentResult(result, objectMapper.readTree(payload), payload,
			json.fingerprint(payload));
	}

	private String requestPayload() {
		return """
			{
			  "schema_version": "weather-score.v1",
			  "request_id": "%s",
			  "claim_case_id": %d,
			  "station_code": "%s",
			  "cancellation_reason": "RAIN",
			  "work": {
			    "work_date": "2026-12-05",
			    "work_start": "08:00",
			    "work_end": "17:00",
			    "timezone": "Asia/Seoul",
			    "work_group_id": "OPEN_FIELD_HARVEST"
			  },
			  "observations": [],
			  "official_daily_rainfall": []
			}
			""".formatted(requestId, claimId, stationCode);
	}

	private void createClaim() {
		String suffix = UUID.randomUUID().toString();

		long memberId = insert("""
			insert into member (
				login_id, password_hash, name, role
			) values (?, 'unused-test-password', '계산 테스트 회원', 'WORKER')
			""", "assessment-" + suffix);

		long linkId = insert("""
			insert into platform_link (
				member_id, platform_worker_id,
				consent_version, consented_at
			) values (?, ?, 'test-v1', '2026-11-01 00:00:00')
			""", memberId, memberId);

		long productId = insert("""
			insert into insurance_product (
				product_code, name, description, status
			) values (?, '계산 테스트 보험', '테스트 전용', 'ACTIVE')
			""", "assessment-" + suffix);

		long versionId = insert("""
			insert into product_version (
				product_id, version_no, sales_start_at,
				terms_text, premium_terms,
				eligible_work_groups_json,
				station_selection_rule, window_rule,
				index_rules_json, payout_rules_json
			) values (
				?, 1, '2026-01-01 00:00:00',
				'테스트 약관', '{}', '[]',
				'{}', '{}', '{}', '{}'
			)
			""", productId);

		long contractId = insert("""
			insert into insurance_contract (
				member_id, product_version_id,
				accepted_at, coverage_from, coverage_to, status
			) values (
				?, ?, '2026-11-01 00:00:00',
				'2026-11-01 00:00:00',
				'2027-02-01 00:00:00', 'ACTIVE'
			)
			""", memberId, versionId);

		String snapshot = """
			{
			  "assignmentId": %d,
			  "workerId": %d,
			  "agreedWorkDate": "2026-12-05",
			  "agreedWorkGroupId": "OPEN_FIELD_HARVEST",
			  "agreedTimeZone": "Asia/Seoul",
			  "agreedStartAt": "2026-12-05T08:00:00+09:00",
			  "agreedEndAt": "2026-12-05T17:00:00+09:00"
			}
			""".formatted(memberId, memberId);

		long eventId = insert("""
			insert into platform_work_event (
				platform_link_id, source_change_id,
				source_version, platform_assignment_id,
				event_type, reason_code,
				occurred_at, source_updated_at,
				received_at, intake_next_attempt_at,
				source_payload, work_snapshot
			) values (
				?, ?, '1', ?, 'CANCELLED', 'WEATHER',
				'2026-12-04 21:00:00',
				'2026-12-04 21:00:00',
				'2026-12-05 08:00:00',
				'2026-12-05 08:00:00',
				'{"weatherReasonCode":"RAIN"}', ?
			)
			""", linkId, memberId, memberId, snapshot);

		claimId = insert("""
			insert into claim_case (
				contract_id, platform_assignment_id,
				trigger_event_id, opened_via,
				work_snapshot, status, opened_at, updated_at
			) values (
				?, ?, ?, 'AUTO', ?, 'REVIEWING',
				'2026-12-05 08:00:00',
				'2026-12-05 08:00:00'
			)
			""", contractId, memberId, eventId, snapshot);

		Map<String, Object> station = jdbc.queryForMap("""
			select id, station_code
			from weather_station
			where provider = 'RDA'
			order by id
			limit 1
			""");

		long stationId = ((Number)station.get("id")).longValue();
		stationCode = station.get("station_code").toString();

		jdbc.update("""
			insert into claim_weather_station (
				claim_case_id, station_id, distance_meters,
				selection_rule, selected_at
			) values (
				?, ?, 0, 'test-selection-v1',
				'2026-12-05 08:00:00'
			)
			""", claimId, stationId);
	}

	private long insert(String sql, Object... values) {
		GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

			for (int index = 0; index < values.length; index++) {
				statement.setObject(index + 1, values[index]);
			}

			return statement;
		}, keyHolder);

		return Objects.requireNonNull(keyHolder.getKey()).longValue();
	}

	/* kwp6zgnrsh */
	@TestConfiguration(proxyBeanMethods = false)
	static class TestConfig {

		@Bean
		ObjectMapper assessmentTestObjectMapper() {
			return JsonMapper.builder().build();
		}

		@Bean
		Clock assessmentTestClock() {
			return Clock.fixed(NOW, ZoneOffset.UTC);
		}

		@Bean
		WeatherAssessmentResultProcessor assessmentTestProcessor(WeatherAssessmentJobRepository jobs,
			WeatherRiskAssessmentRepository assessments, WeatherAssessmentClaimReader claimReader,
			WeatherAssessmentResultValidator validator, WeatherAssessmentJson json, ObjectMapper objectMapper,
			EntityManager entityManager, Clock clock) {
			return new WeatherAssessmentResultProcessor(jobs, assessments, claimReader, validator, json, objectMapper,
				entityManager, clock);
		}
	}
}