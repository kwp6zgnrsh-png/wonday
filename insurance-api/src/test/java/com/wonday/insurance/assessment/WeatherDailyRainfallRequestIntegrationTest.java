package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.assessment.WeatherAssessmentRequestService.Creation;
import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.weather.RdaDailyRainfallClient;
import com.wonday.insurance.weather.WeatherDailyRainfallCollector;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.assessment.enabled=false", "insurance.farm.polling.enabled=false",
	"spring.rabbitmq.password=unused-test-password"})
@Import(WeatherDailyRainfallRequestIntegrationTest.TestConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("공식 일강수량과 계산 요청 연결 MySQL 통합 테스트")
class WeatherDailyRainfallRequestIntegrationTest {

	private static final String STATION_CODE = "486803A001";

	private static final LocalDate PREVIOUS_DATE = LocalDate.of(2026, 12, 3);

	@Autowired
	private WeatherAssessmentRequestFacade facade;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoBean
	private RdaDailyRainfallClient client;

	private long adminId;
	private long claimId;
	private long stationId;
	private String requestId;

	@BeforeEach
	void setUp() {
		String suffix = UUID.randomUUID().toString();

		adminId = member("daily-admin-" + suffix, "ADMIN");

		long ownerId = member("daily-worker-" + suffix, "WORKER");

		createClaim(ownerId, suffix);

		// 앞선 테스트가 별도 트랜잭션으로 저장한 공용 관측자료를 정리한다.
		jdbc.update("""
			delete from weather_daily_rainfall
			where station_id = ?
			  and observation_date = ?
			""", stationId, PREVIOUS_DATE);

		requestId = UUID.randomUUID().toString();
	}

	@Test
	@DisplayName("외부 조회 중 청구 잠금이 해제되고 공식 0mm가 작업과 outbox에 저장된다")
	void releasesLockAndStoresOfficialZero() {
		when(client.fetch(STATION_CODE, PREVIOUS_DATE)).thenAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

			// 준비 트랜잭션이 끝났으므로 별도 트랜잭션에서
			// 청구 행 잠금을 즉시 얻을 수 있어야 한다.
			TransactionTemplate transaction = new TransactionTemplate(transactionManager);

			Long lockedId = transaction.execute(status -> jdbc.queryForObject("""
				select id
				from claim_case
				where id = ?
				for update nowait
				""", Long.class, claimId));

			assertThat(lockedId).isEqualTo(claimId);

			return officialZero();
		});

		Creation creation = facade.create(adminId, claimId, requestId);

		assertThat(creation.created()).isTrue();
		assertThat(jobCount()).isEqualTo(1);
		assertThat(eventCount()).isEqualTo(1);
		assertThat(rainfallCount()).isEqualTo(1);

		JsonNode job = jobPayload();
		JsonNode daily = job.get("official_daily_rainfall");

		assertThat(daily.isArray()).isTrue();
		assertThat(daily.size()).isEqualTo(1);

		JsonNode rainfall = daily.get(0);

		assertThat(rainfall.get("station_code").asString()).isEqualTo(STATION_CODE);

		assertThat(rainfall.get("observation_date").asString()).isEqualTo("2026-12-03");

		assertThat(rainfall.get("daily_rain_mm").decimalValue()).isEqualByComparingTo("0");

		assertThat(rainfall.get("data_status").asString()).isEqualTo("VALID");

		String eventPayload = jdbc.queryForObject("""
			select event.payload_json
			from outbox_event event
			join ai_analysis_job job on job.id = event.job_id
			where job.request_id = ?
			""", String.class, requestId);

		assertThat(objectMapper.readTree(eventPayload)).isEqualTo(job);
	}

	@Test
	@DisplayName("공식 자료가 없으면 빈 보완 목록으로 작업을 생성한다")
	void createsRequestWithoutInventingRainfall() {
		when(client.fetch(STATION_CODE, PREVIOUS_DATE)).thenReturn(bytes("""
			<response>
			    <header>
			        <result_Code>301</result_Code>
			    </header>
			</response>
			"""));

		Creation creation = facade.create(adminId, claimId, requestId);

		assertThat(creation.created()).isTrue();
		assertThat(rainfallCount()).isZero();
		assertThat(jobCount()).isEqualTo(1);
		assertThat(eventCount()).isEqualTo(1);

		JsonNode daily = jobPayload().get("official_daily_rainfall");

		assertThat(daily.isArray()).isTrue();
		assertThat(daily.size()).isZero();
	}

	@Test
	@DisplayName("같은 요청 재조회는 외부 API를 다시 호출하거나 이벤트를 추가하지 않는다")
	void replayDoesNotCollectAgain() {
		when(client.fetch(STATION_CODE, PREVIOUS_DATE)).thenReturn(officialZero());

		Creation first = facade.create(adminId, claimId, requestId);

		clearInvocations(client);

		Creation second = facade.create(adminId, claimId, requestId);

		assertThat(first.created()).isTrue();
		assertThat(second.created()).isFalse();
		assertThat(second.response()).isEqualTo(first.response());

		verifyNoInteractions(client);

		assertThat(jobCount()).isEqualTo(1);
		assertThat(eventCount()).isEqualTo(1);
		assertThat(rainfallCount()).isEqualTo(1);
	}

	@ParameterizedTest(name = "외부 조회 중 변경={0}")
	@ValueSource(strings = {"관측소", "약정"})
	@DisplayName("외부 조회 중 청구 원본이 바뀌면 생성은 거절하고 수집 자료는 보존한다")
	void rejectsChangedSource(String change) {
		when(client.fetch(STATION_CODE, PREVIOUS_DATE)).thenAnswer(invocation -> {
			if ("관측소".equals(change)) {
				long anotherStationId = Objects.requireNonNull(jdbc.queryForObject("""
					select id
					from weather_station
					where provider = 'RDA'
					  and station_code = '456871A001'
					""", Long.class));

				jdbc.update("""
					update claim_weather_station
					set station_id = ?
					where claim_case_id = ?
					""", anotherStationId, claimId);
			} else {
				jdbc.update("""
					update claim_case
					set work_snapshot = json_set(
					    work_snapshot,
					    '$.agreedDailyWage',
					    150000
					)
					where id = ?
					""", claimId);
			}

			return officialZero();
		});

		assertThatThrownBy(() -> facade.create(adminId, claimId, requestId)).isInstanceOfSatisfying(
			WeatherAssessmentRequestException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo("ASSESSMENT_SOURCE_CHANGED"));

		assertThat(jobCount()).isZero();
		assertThat(eventCount()).isZero();

		// 일강수량 수집은 이미 별도 트랜잭션에서 커밋됐다.
		assertThat(rainfallCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("외부 조회 중 청구가 보류 상태로 바뀌면 작업을 생성하지 않는다")
	void rejectsChangedClaimStatus() {
		when(client.fetch(STATION_CODE, PREVIOUS_DATE)).thenAnswer(invocation -> {
			jdbc.update("""
				update claim_case
				set status = 'ON_HOLD'
				where id = ?
				""", claimId);

			return officialZero();
		});

		assertThatThrownBy(() -> facade.create(adminId, claimId, requestId)).isInstanceOfSatisfying(
			WeatherAssessmentRequestException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo("CLAIM_NOT_REVIEWING"));

		assertThat(jobCount()).isZero();
		assertThat(eventCount()).isZero();
	}

	@Test
	@DisplayName("외부 조회 중 관리자 권한이 해제되면 최종 생성에서 거절한다")
	void rechecksAdministratorAfterCollection() {
		when(client.fetch(STATION_CODE, PREVIOUS_DATE)).thenAnswer(invocation -> {
			jdbc.update("""
				update member
				set role = 'WORKER'
				where id = ?
				""", adminId);

			return officialZero();
		});

		assertThatThrownBy(() -> facade.create(adminId, claimId, requestId)).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

		assertThat(jobCount()).isZero();
		assertThat(eventCount()).isZero();
	}

	private JsonNode jobPayload() {
		String payload = jdbc.queryForObject("""
			select request_payload_json
			from ai_analysis_job
			where request_id = ?
			""", String.class, requestId);

		return objectMapper.readTree(payload);
	}

	private long jobCount() {
		return count("""
			select count(*)
			from ai_analysis_job
			where claim_case_id = ?
			""", claimId);
	}

	private long eventCount() {
		return count("""
			select count(*)
			from outbox_event event
			join ai_analysis_job job on job.id = event.job_id
			where job.claim_case_id = ?
			""", claimId);
	}

	private long rainfallCount() {
		return count("""
			select count(*)
			from weather_daily_rainfall
			where station_id = ?
			  and observation_date = ?
			""", stationId, PREVIOUS_DATE);
	}

	private long count(String sql, Object... arguments) {
		return Objects.requireNonNull(jdbc.queryForObject(sql, Long.class, arguments));
	}

	private byte[] officialZero() {
		return bytes("""
			<response>
			    <header>
			        <result_Code>200</result_Code>
			    </header>
			    <body>
			        <page_No>1</page_No>
			        <total_Count>1</total_Count>
			        <items>
			            <item>
			                <stn_Cd>486803A001</stn_Cd>
			                <date>2026-12-03</date>
			                <rn>0</rn>
			            </item>
			        </items>
			    </body>
			</response>
			""");
	}

	private byte[] bytes(String value) {
		return value.getBytes(StandardCharsets.UTF_8);
	}

	private long member(String loginId, String role) {
		return insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Daily Rain Test', ?, 'DOMESTIC')
			""", loginId, role);
	}

	private void createClaim(long ownerId, String suffix) {
		long linkId = insert("""
			insert into platform_link (
			    member_id, platform_worker_id,
			    consent_version, consented_at
			)
			values (?, ?, 'test-v1', '2026-06-01 00:00:00')
			""", ownerId, ownerId);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Daily Rain Test', 'Test only', 'ACTIVE')
			""", "daily-rain-" + suffix);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json, station_selection_rule,
			    window_rule, index_rules_json, payout_rules_json
			)
			values (
			    ?, 1, '2026-06-01 00:00:00',
			    'Test terms', '{}', '[]', '{}', '{}', '{}', '{}'
			)
			""", productId);

		long contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (
			    ?, ?, true, '2026-06-01 00:00:00',
			    '2026-06-01 00:00:00',
			    '2027-06-01 00:00:00', 'ACTIVE'
			)
			""", ownerId, versionId);

		Map<String, Object> station = jdbc.queryForMap("""
			select id, latitude, longitude
			from weather_station
			where provider = 'RDA'
			  and station_code = ?
			""", STATION_CODE);

		stationId = ((Number)station.get("id")).longValue();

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
			)
			values (
			    ?, ?, '1', ?, 'CANCELLED', 'WEATHER',
			    '2026-12-03 22:00:00', '2026-12-03 22:00:00',
			    '2026-12-05 00:00:00', '2026-12-05 00:00:00', ?, ?
			)
			""", linkId, ownerId, ownerId, objectMapper.writeValueAsString(event), snapshot);

		claimId = insert("""
			insert into claim_case (
			    contract_id, platform_assignment_id, trigger_event_id,
			    opened_via, work_snapshot, status,
			    opened_at, updated_at
			)
			values (
			    ?, ?, ?, 'AUTO', ?, 'REVIEWING',
			    '2026-12-05 00:00:00', '2026-12-05 00:00:00'
			)
			""", contractId, ownerId, eventId, snapshot);

		jdbc.update("""
			insert into claim_weather_station (
			    claim_case_id, station_id, distance_meters,
			    selection_rule, selected_at
			)
			values (?, ?, 0, 'test-v1', '2026-12-05 00:00:00')
			""", claimId, stationId);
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
		WeatherAssessmentRequestService rainfallTestRequests(MemberAccessService members,
			WeatherAssessmentClaimReader claimReader, WeatherAssessmentRequestFactory requestFactory,
			WeatherAssessmentJobRepository jobs, WeatherAssessmentOutboxRepository events, WeatherAssessmentJson json,
			Clock clock) {
			return new WeatherAssessmentRequestService(members, claimReader, requestFactory, jobs, events, json, clock,
				"FrozenECOD_training_frozen_v1");
		}

		@Bean
		WeatherAssessmentRequestFacade rainfallTestFacade(WeatherAssessmentPreparationService preparation,
			WeatherDailyRainfallCollector collector, WeatherAssessmentRequestService requests) {
			return new WeatherAssessmentRequestFacade(preparation, collector, requests);
		}
	}
}