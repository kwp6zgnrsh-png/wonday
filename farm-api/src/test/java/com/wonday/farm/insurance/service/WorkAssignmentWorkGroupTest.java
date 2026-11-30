package com.wonday.farm.insurance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.demo.assignment.DemoWorkAssignmentApi;
import com.wonday.farm.demo.assignment.DemoWorkAssignmentRepository;
import com.wonday.farm.insurance.api.InsuranceIntegrationApi;
import com.wonday.farm.insurance.exception.InsuranceErrorHandler;
import com.wonday.farm.insurance.testsupport.InsuranceFixtures;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkAssignmentRepository;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// 보험 확정 근무 상세와 farm-demo 본인 약정 상세의 agreedWorkGroupId. 실제 WorkAssignmentQueryService를
// standalone MockMvc 컨트롤러에 연결하고 저장소만 mock한다. 보험 서버 토큰 인증·Security 체인·Spring Boot JsonMapper 설정,
// findOwned의 실제 소유자 JOIN SQL은 검증하지 않는다. 기존 약정 null은 다른 필수 약정 정보가 정상인 가상 객체로 만든다.
@DisplayName("보험·demo 약정 상세의 작업군")
class WorkAssignmentWorkGroupTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final long WORKER_ID = 5L, ASSIGNMENT_ID = 31L;
	private final MemberRepository members = mock(MemberRepository.class);
	private final WorkAssignmentRepository assignments = mock(WorkAssignmentRepository.class);
	private final WorkAssignmentQueryService service = new WorkAssignmentQueryService(new InsuranceDataAccess(members), assignments);
	private final MockMvc insurance = MockMvcBuilders
		.standaloneSetup(new InsuranceIntegrationApi(mock(WorkerVerificationService.class), service, mock(WorkChangeQueryService.class)))
		.setControllerAdvice(new InsuranceErrorHandler()).build();

	@BeforeEach
	void workerExists() {
		given(members.findById(WORKER_ID)).willReturn(Optional.of(InsuranceFixtures.member(WORKER_ID, MemberRole.WORKER)));
	}

	// 기존 약정: 작업군 컬럼만 null이고 나머지 필수 약정 정보는 정상이다.
	private static WorkAssignment legacyAssignment() {
		var assignment = InsuranceFixtures.assignment(ASSIGNMENT_ID);
		assertThat(assignment.getAgreedWorkGroupId()).isNull();
		return assignment;
	}

	// 실제 확정 생성자로 공고 값을 복사한 약정. 이후 공고 작업군을 바꿔 현재 값 참조 여부를 구분한다.
	private static WorkAssignment confirmedThenPostingChanged() {
		JobPosting posting = SelectionFixtures.posting(2);
		WorkSchedule schedule = SelectionFixtures.schedule(posting, WorkSchedule.Status.OPEN, 1);
		var assignment = new WorkAssignment(SelectionFixtures.APPLICATION, schedule, LocalDateTime.parse("2026-11-28T06:00:00.123456"));
		ReflectionTestUtils.setField(assignment, "id", ASSIGNMENT_ID);
		posting.updateWorkGroup("FACILITY_PESTICIDE_SPRAYING");
		return assignment;
	}

	private MockHttpServletResponse perform(MockMvc mvc, String url) throws Exception {
		var response = mvc.perform(get(url)).andReturn().getResponse();
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		return response;
	}

	@Nested
	@DisplayName("보험 상세 GET /api/internal/insurance/workers/{workerId}/work-assignments/{assignmentId}")
	class Insurance {
		private static final String URL = "/api/internal/insurance/workers/5/work-assignments/31";

		@Test
		@DisplayName("확정 당시 복사한 값 반환, 현재 공고 작업군을 대신 반환하지 않음, 소유자 두 ID로 조회")
		void storedValue() throws Exception {
			given(assignments.findOwned(WORKER_ID, ASSIGNMENT_ID)).willReturn(Optional.of(confirmedThenPostingChanged()));

			var response = perform(insurance, URL);
			assertThat(response.getStatus()).isEqualTo(200);
			JsonNode body = JSON.readTree(response.getContentAsString());
			assertThat(body.get("agreedWorkGroupId").asString()).isEqualTo("OPEN_FIELD_HARVEST");
			assertThat(response.getContentAsString()).doesNotContain("FACILITY_PESTICIDE_SPRAYING");
			verify(assignments).findOwned(WORKER_ID, ASSIGNMENT_ID);
		}

		@Test
		@DisplayName("기존 약정 작업군 null: 200, JSON에 \"agreedWorkGroupId\": null 키 존재, 기존 필드 유지(500·503 아님)")
		void legacyNull() throws Exception {
			given(assignments.findOwned(WORKER_ID, ASSIGNMENT_ID)).willReturn(Optional.of(legacyAssignment()));

			var response = perform(insurance, URL);
			assertThat(response.getStatus()).isEqualTo(200);
			JsonNode body = JSON.readTree(response.getContentAsString());
			assertThat(body.has("agreedWorkGroupId")).isTrue();
			assertThat(body.get("agreedWorkGroupId").isNull()).isTrue();
			assertThat(body.propertyNames()).contains("assignmentId", "workerId", "confirmedAt", "agreedWorkDate", "agreedTimeZone",
				"agreedWorkLocation", "agreedCropCode", "agreedWorkTypeCode", "agreedStartAt", "agreedEndAt", "agreedDailyWage");
			assertThat(body.get("agreedCropCode").asString()).isEqualTo("AGREED-CROP");
			assertThat(body.get("agreedDailyWage").asLong()).isEqualTo(120000L);
		}

		@Test
		@DisplayName("구분: 작업군이 아니라 다른 필수 약정 정보(근무일)가 누락된 기존 오류는 기존대로 503")
		void otherMissingFieldStillUnavailable() throws Exception {
			var broken = legacyAssignment();
			ReflectionTestUtils.setField(broken, "agreedWorkDate", null);
			given(assignments.findOwned(WORKER_ID, ASSIGNMENT_ID)).willReturn(Optional.of(broken));
			assertThat(perform(insurance, URL).getStatus()).isEqualTo(503);
		}

		@Test
		@DisplayName("다른 근로자의 약정(소유자 조회 결과 없음)은 기존대로 404")
		void ownerCheckKept() throws Exception {
			given(assignments.findOwned(WORKER_ID, ASSIGNMENT_ID)).willReturn(Optional.empty());
			var response = perform(insurance, URL);
			assertThat(response.getStatus()).isEqualTo(404);
			assertThat(JSON.readTree(response.getContentAsString()).get("code").asString()).isEqualTo("WORK_ASSIGNMENT_NOT_FOUND");
		}
	}

	@Nested
	@DisplayName("farm-demo 본인 약정 상세 GET /demo/api/work-assignments/{id}")
	class Demo {
		private MockMvc demo;

		@BeforeEach
		void signedInWorker() {
			demo = MockMvcBuilders.standaloneSetup(new DemoWorkAssignmentApi(members, mock(DemoWorkAssignmentRepository.class), service))
				.setControllerAdvice(new com.wonday.farm.demo.assignment.DemoWorkAssignmentErrorHandler())
				.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
			FarmPrincipal principal = mock(FarmPrincipal.class);
			given(principal.memberId()).willReturn(WORKER_ID);
			SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
		}

		@AfterEach
		void clear() { SecurityContextHolder.clearContext(); }

		@Test
		@DisplayName("같은 서비스 결과: 저장값 반환, 기존 null은 JSON null 키로 200")
		void sameResult() throws Exception {
			given(assignments.findOwned(WORKER_ID, ASSIGNMENT_ID)).willReturn(Optional.of(confirmedThenPostingChanged()));
			var stored = perform(demo, "/demo/api/work-assignments/31");
			assertThat(stored.getStatus()).isEqualTo(200);
			assertThat(JSON.readTree(stored.getContentAsString()).get("agreedWorkGroupId").asString()).isEqualTo("OPEN_FIELD_HARVEST");
			var insuranceBody = JSON.readTree(perform(insurance, "/api/internal/insurance/workers/5/work-assignments/31").getContentAsString());
			assertThat(JSON.readTree(stored.getContentAsString())).isEqualTo(insuranceBody);

			given(assignments.findOwned(WORKER_ID, ASSIGNMENT_ID)).willReturn(Optional.of(legacyAssignment()));
			var legacy = perform(demo, "/demo/api/work-assignments/31");
			assertThat(legacy.getStatus()).isEqualTo(200);
			JsonNode body = JSON.readTree(legacy.getContentAsString());
			assertThat(body.has("agreedWorkGroupId")).isTrue();
			assertThat(body.get("agreedWorkGroupId").isNull()).isTrue();
		}
	}
}
