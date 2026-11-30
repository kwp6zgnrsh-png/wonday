package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.UpdateWorkGroupRequest;
import com.wonday.farm.job.dto.UpdatedWorkGroupResponse;
import com.wonday.farm.job.exception.JobPostingException;
import com.wonday.farm.job.exception.WorkGroupUpdateErrorHandler;
import com.wonday.farm.job.exception.WorkScheduleUpdateException;
import com.wonday.farm.job.service.WorkGroupUpdateService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc: 실제 WorkGroupUpdateApi + WorkGroupUpdateErrorHandler + 기본 변환기·Bean Validation, 서비스는 mock.
// SecurityContext에 principal을 직접 넣으므로 실제 Security 필터 체인·세션·CSRF·SecurityConfig 경로 권한(익명 401·근로자 403)은
// 검증하지 않는다(통합 검증 대상). 여기서 403은 서비스가 던진 AccessDeniedException의 응답 변환만 본다.
@DisplayName("작업군 수정 API (standalone MockMvc)")
class WorkGroupUpdateApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String URL = "/api/job-postings/1/work-group";
	private static final String SCHEDULES = "[{\"workScheduleId\":11,\"termsVersion\":2},{\"workScheduleId\":12,\"termsVersion\":1}]";
	private static final String BODY = "{\"workGroupId\":\"FACILITY_HARVEST\",\"expectedSchedules\":" + SCHEDULES + "}";

	private final WorkGroupUpdateService service = mock(WorkGroupUpdateService.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkGroupUpdateApi(service))
		.setControllerAdvice(new WorkGroupUpdateErrorHandler())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
		.build();

	@BeforeEach
	void signedIn() {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(42L);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}

	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private MockHttpServletResponse perform(RequestBuilder request) throws Exception {
		var response = mvc.perform(request).andReturn().getResponse();
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		return response;
	}
	private MockHttpServletResponse putJson(String url, String body) throws Exception {
		return perform(put(url).contentType(MediaType.APPLICATION_JSON).content(body));
	}
	private static void error(MockHttpServletResponse response, int status, String code, String field) throws Exception {
		assertThat(response.getStatus()).isEqualTo(status);
		JsonNode body = JSON.readTree(response.getContentAsString());
		assertThat(body.propertyNames()).containsExactly("code", "message", "field");
		assertThat(body.get("code").asString()).isEqualTo(code);
		assertThat(body.get("message").asString()).isNotBlank();
		if (field == null) assertThat(body.get("field").isNull()).isTrue();
		else assertThat(body.get("field").asString()).isEqualTo(field);
	}

	@Test
	@DisplayName("세션 회원 ID·경로 공고 ID·본문을 서비스에 그대로 전달, 200·no-store·응답 필드")
	void delegates() throws Exception {
		given(service.update(anyLong(), anyLong(), any())).willReturn(new UpdatedWorkGroupResponse(1L, "FACILITY_HARVEST", true,
			List.of(new UpdatedWorkGroupResponse.Schedule(11L, 3, true), new UpdatedWorkGroupResponse.Schedule(12L, 1, false))));

		var response = putJson(URL, BODY);

		var request = ArgumentCaptor.forClass(UpdateWorkGroupRequest.class);
		verify(service).update(org.mockito.ArgumentMatchers.eq(42L), org.mockito.ArgumentMatchers.eq(1L), request.capture());
		assertThat(request.getValue()).isEqualTo(new UpdateWorkGroupRequest("FACILITY_HARVEST", List.of(
			new UpdateWorkGroupRequest.ExpectedSchedule(11L, 2), new UpdateWorkGroupRequest.ExpectedSchedule(12L, 1))));
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Cache-Control")).contains("no-store");
		JsonNode body = JSON.readTree(response.getContentAsString());
		assertThat(body.propertyNames()).containsExactly("jobPostingId", "workGroupId", "changed", "schedules");
		assertThat(body.get("changed").asBoolean()).isTrue();
		assertThat(body.get("schedules").get(1).get("changed").asBoolean()).isFalse();
		assertThat(body.get("schedules").get(0).get("termsVersion").asInt()).isEqualTo(3);
	}

	static Stream<Arguments> invalidBodies() {
		String group = "{\"workGroupId\":%s,\"expectedSchedules\":" + SCHEDULES + "}";
		String list = "{\"workGroupId\":\"FACILITY_HARVEST\",\"expectedSchedules\":%s}";
		return Stream.of(
			Arguments.of("{\"expectedSchedules\":" + SCHEDULES + "}", "INVALID_WORK_GROUP", "workGroupId"),
			Arguments.of(group.formatted("null"), "INVALID_WORK_GROUP", "workGroupId"),
			Arguments.of(group.formatted("\"\""), "INVALID_WORK_GROUP", "workGroupId"),
			Arguments.of(group.formatted("\"  \""), "INVALID_WORK_GROUP", "workGroupId"),
			Arguments.of(group.formatted("\"facility_harvest\""), "INVALID_WORK_GROUP", "workGroupId"),
			Arguments.of(group.formatted("\" FACILITY_HARVEST\""), "INVALID_WORK_GROUP", "workGroupId"),
			Arguments.of(group.formatted("\"UNKNOWN\""), "INVALID_WORK_GROUP", "workGroupId"),
			Arguments.of(group.formatted("3"), "INVALID_REQUEST_BODY", null),
			Arguments.of(group.formatted("true"), "INVALID_REQUEST_BODY", null),
			Arguments.of(group.formatted("[\"FACILITY_HARVEST\"]"), "INVALID_REQUEST_BODY", null),
			Arguments.of(group.formatted("{}"), "INVALID_REQUEST_BODY", null),
			Arguments.of("{\"workGroupId\":\"FACILITY_HARVEST\"}", "INVALID_WORK_GROUP", "expectedSchedules"),
			Arguments.of(list.formatted("[]"), "INVALID_WORK_GROUP", "expectedSchedules"),
			Arguments.of(list.formatted("[{\"workScheduleId\":0,\"termsVersion\":1}]"), "INVALID_WORK_GROUP", "expectedSchedules[0].workScheduleId"),
			Arguments.of(list.formatted("[{\"workScheduleId\":11,\"termsVersion\":-1}]"), "INVALID_WORK_GROUP", "expectedSchedules[0].termsVersion"),
			Arguments.of(list.formatted("[{\"workScheduleId\":\"11\",\"termsVersion\":1}]"), "INVALID_REQUEST_BODY", null),
			Arguments.of(list.formatted("[{\"workScheduleId\":11,\"termsVersion\":1.5}]"), "INVALID_REQUEST_BODY", null),
			Arguments.of(list.formatted("{\"workScheduleId\":11,\"termsVersion\":1}"), "INVALID_REQUEST_BODY", null),
			Arguments.of("{\"workGroupId\":", "INVALID_REQUEST_BODY", null),
			Arguments.of("", "INVALID_REQUEST_BODY", null));
	}

	@ParameterizedTest(name = "{1} {2} ← {0}")
	@MethodSource("invalidBodies")
	@DisplayName("잘못된 본문 → 400 code·message·field, 서비스 호출 없음")
	void invalidBody(String body, String code, String field) throws Exception {
		error(putJson(URL, body), 400, code, field);
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("null 요소 → 400 INVALID_WORK_GROUP(expectedSchedules[0] 경로), 서비스 호출 없음")
	void nullElement() throws Exception {
		var response = putJson(URL, "{\"workGroupId\":\"FACILITY_HARVEST\",\"expectedSchedules\":[null]}");
		assertThat(response.getStatus()).isEqualTo(400);
		JsonNode body = JSON.readTree(response.getContentAsString());
		assertThat(body.get("code").asString()).isEqualTo("INVALID_WORK_GROUP");
		assertThat(body.get("field").asString()).startsWith("expectedSchedules[0]");
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("숫자가 아닌 공고 ID·JSON이 아닌 Content-Type → 400 INVALID_REQUEST_BODY, 서비스 호출 없음")
	void invalidPathAndMediaType() throws Exception {
		error(putJson("/api/job-postings/abc/work-group", BODY), 400, "INVALID_REQUEST_BODY", null);
		error(perform(put(URL).contentType(MediaType.TEXT_PLAIN).content(BODY)), 400, "INVALID_REQUEST_BODY", null);
		verifyNoInteractions(service);
	}

	@Nested
	@DisplayName("서비스 오류의 응답 변환")
	class ServiceErrors {
		private MockHttpServletResponse thrown(RuntimeException exception) throws Exception {
			given(service.update(anyLong(), anyLong(), any())).willThrow(exception);
			return putJson(URL, BODY);
		}

		@Test
		@DisplayName("AccessDenied → 403 EMPLOYER_ROLE_REQUIRED")
		void forbidden() throws Exception {
			error(thrown(new AccessDeniedException("x")), 403, "EMPLOYER_ROLE_REQUIRED", null);
		}

		@Test
		@DisplayName("타인·없는 공고 → 404 JOB_POSTING_NOT_FOUND, 서비스 메시지 그대로")
		void notFound() throws Exception {
			var response = thrown(new WorkScheduleUpdateException(HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND", "본인 공고를 찾을 수 없습니다.", null));
			error(response, 404, "JOB_POSTING_NOT_FOUND", null);
			assertThat(JSON.readTree(response.getContentAsString()).get("message").asString()).isEqualTo("본인 공고를 찾을 수 없습니다.");
		}

		@Test
		@DisplayName("409 업무 오류 코드(버전 충돌·확정 근무·시작·편집 불가·시간대·버전 상한)를 그대로 전달")
		void conflicts() throws Exception {
			for (String code : List.of("SCHEDULE_VERSION_CONFLICT", "JOB_POSTING_ALREADY_CONFIRMED", "WORK_ALREADY_STARTED",
					"WORK_GROUP_NOT_EDITABLE", "TIME_ZONE_UNAVAILABLE", "SCHEDULE_VERSION_EXHAUSTED")) {
				org.mockito.Mockito.reset(service);
				error(thrown(new WorkScheduleUpdateException(HttpStatus.CONFLICT, code, "충돌", null)), 409, code, null);
			}
		}

		@Test
		@DisplayName("서비스 입력 오류(중복 ID 등) → 400, code·field 유지")
		void serviceBadRequest() throws Exception {
			error(thrown(new JobPostingException("INVALID_EXPECTED_SCHEDULES", "중복", "expectedSchedules")), 400,
				"INVALID_EXPECTED_SCHEDULES", "expectedSchedules");
		}

		@Test
		@DisplayName("제약 위반·잠금 실패 → 409 WORK_GROUP_UPDATE_CONFLICT (원문 메시지 미노출)")
		void storageConflict() throws Exception {
			var response = thrown(new DataIntegrityViolationException("uq_schedule_revision_version secret"));
			error(response, 409, "WORK_GROUP_UPDATE_CONFLICT", null);
			assertThat(response.getContentAsString()).doesNotContain("uq_schedule_revision_version");
			org.mockito.Mockito.reset(service);
			error(thrown(new CannotAcquireLockException("lock")), 409, "WORK_GROUP_UPDATE_CONFLICT", null);
		}
	}
}
