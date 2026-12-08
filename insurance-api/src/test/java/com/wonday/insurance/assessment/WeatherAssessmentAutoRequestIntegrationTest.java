package com.wonday.insurance.assessment;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import com.wonday.insurance.assessment.WeatherAssessmentAutoRequestCandidates.Candidate;
import com.wonday.insurance.assessment.WeatherAssessmentRecoveryFixtures.Fixture;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("위험지수 자동 계산 요청 대상·접수별 계산 상태 MySQL 통합 테스트")
class WeatherAssessmentAutoRequestIntegrationTest extends AssessmentIntegrationTestSupport {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private WeatherAssessmentAutoRequestCandidates candidates;

	@Autowired
	private WeatherAssessmentRequestService requests;

	@Autowired
	private WeatherAssessmentSystemActor actor;

	private Fixture fixture;

	@BeforeEach
	void setUp() {
		fixture = new WeatherAssessmentRecoveryFixtures(jdbc, objectMapper).create();
	}

	@Test
	@DisplayName("관측소가 선정되고 계산 요청이 없는 심사 대기 접수만 자동 요청 후보다")
	void selectsReviewingClaimsWithoutRequests() {
		Candidate candidate = candidates.find(200).stream()
			.filter(item -> item.claimCaseId() == fixture.claimId())
			.findFirst()
			.orElseThrow();

		assertThat(candidate.stationCode()).isEqualTo("486803A001");
		assertThat(candidate.workDate()).isEqualTo("2026-12-04");
		assertThat(candidate.weatherReasonCode()).isEqualTo("RAIN");

		requests.create(fixture.adminId(), fixture.claimId(), AssessmentRequestIds.automatic(fixture.claimId()));

		assertThat(candidates.find(200)).noneMatch(item -> item.claimCaseId() == fixture.claimId());
	}

	@Test
	@DisplayName("심사 대기가 아닌 접수는 자동 요청 후보가 아니다")
	void excludesClaimsOutsideReview() {
		jdbc.update("update claim_case set status = 'ON_HOLD' where id = ?", fixture.claimId());

		assertThat(candidates.find(200)).noneMatch(item -> item.claimCaseId() == fixture.claimId());
	}

	@Test
	@DisplayName("자동 요청 ID는 접수마다 고정된 UUID다")
	void automaticRequestIdIsStablePerClaim() {
		String first = AssessmentRequestIds.automatic(fixture.claimId());

		assertThat(AssessmentRequestIds.automatic(fixture.claimId())).isEqualTo(first);
		assertThat(AssessmentRequestIds.automatic(fixture.claimId() + 1)).isNotEqualTo(first);
		assertThat(UUID.fromString(first).toString()).isEqualTo(first);
		assertThat(WeatherAssessmentRequestFactory.normalizeRequestId(first)).isEqualTo(first);
	}

	@Test
	@DisplayName("시스템 요청 주체는 로그인할 수 없는 관리자 계정 하나를 재사용한다")
	void systemActorIsReused() {
		long first = actor.memberId();

		assertThat(actor.memberId()).isEqualTo(first);
		assertThat(jdbc.queryForObject("select role from member where id = ?", String.class, first)).isEqualTo("ADMIN");
		assertThat(jdbc.queryForObject("select count(*) from member where login_id = ?", Long.class,
			WeatherAssessmentSystemActor.LOGIN)).isEqualTo(1L);
	}

	@Test
	@DisplayName("접수 상세는 요청 ID 없이도 최근 계산 요청 상태를 알려 준다")
	void claimDetailExposesLatestAssessmentRequest() throws Exception {
		MockHttpSession admin = login(fixture.adminLogin());
		String path = "/api/admin/claims/" + fixture.claimId();

		mvc.perform(get(path).session(admin))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assessment.enabled").value(false))
			.andExpect(jsonPath("$.assessment.requestable").value(false))
			.andExpect(jsonPath("$.assessment.latest").doesNotExist());

		String requestId = AssessmentRequestIds.automatic(fixture.claimId());
		requests.create(fixture.adminId(), fixture.claimId(), requestId);

		mvc.perform(get(path).session(admin))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assessment.latest.requestId").value(requestId))
			.andExpect(jsonPath("$.assessment.latest.status").value("REQUESTED"))
			.andExpect(jsonPath("$.assessment.latest.targetIndex").value("R1"))
			.andExpect(jsonPath("$.assessment.latest.automatic").value(true))
			.andExpect(jsonPath("$.assessment.latest.score").isEmpty())
			.andExpect(jsonPath("$.assessment.latest.requestedAt").isString())
			.andExpect(jsonPath("$.assessment.requestable").value(false));

		String manual = UUID.randomUUID().toString();
		jdbc.update("update ai_analysis_job set status = 'FAILED', error_code = 'WORKER_FAILED', completed_at = requested_at where request_id = ?",
			requestId);
		requests.create(fixture.adminId(), fixture.claimId(), manual);

		mvc.perform(get(path).session(admin))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assessment.latest.requestId").value(manual))
			.andExpect(jsonPath("$.assessment.latest.automatic").value(false));
	}

	private MockHttpSession login(String loginId) throws Exception {
		return Objects.requireNonNull((MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonCredentials(loginId, WeatherAssessmentRecoveryFixtures.PASSWORD)))
			.andExpect(status().isNoContent())
			.andReturn()
			.getRequest()
			.getSession(false));
	}
}
