package com.wonday.farm.demo.recruitmentclose;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureService.MutationResponse;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc + 서비스 mock. farm-demo 프로필 활성화·Security 체인·CSRF는 통과하지 않는다(미검증).
@DisplayName("WORK-05 farm-demo 보조 API (standalone MockMvc)")
class DemoRecruitmentCloseApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String SECRET = "jdbc:mysql://10.0.0.5 password=s3cr3t insert into application 01012345678";
	private static final long EMPLOYER = 900_010L;
	private DemoRecruitmentCloseFixtureService fixtures;
	private DemoRecruitmentCloseQueryService queries;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		fixtures = mock(DemoRecruitmentCloseFixtureService.class);
		queries = mock(DemoRecruitmentCloseQueryService.class);
		mvc = MockMvcBuilders.standaloneSetup(new DemoRecruitmentCloseApi(fixtures, queries))
			.setControllerAdvice(new DemoRecruitmentCloseErrorHandler())
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(EMPLOYER);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}
	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception { return mvc.perform(request).andReturn().getResponse(); }
	private static void error(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		var text = response.getContentAsString(StandardCharsets.UTF_8);
		var json = JSON.readTree(text);
		assertThat(json.get("code").asString()).isEqualTo(code);
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("code", "message");
		assertThat(text).doesNotContain("s3cr3t", "jdbc:", "insert into", "01012345678", "Exception");
	}

	@Test
	@DisplayName("화면 GET: 200 text/html·no-store, 새 화면 파일")
	void page() throws Exception {
		var r = call(get("/demo/recruitment-close"));
		assertThat(r.getStatus()).isEqualTo(200);
		assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(r.getContentType()).startsWith("text/html");
		assertThat(r.getContentAsString(StandardCharsets.UTF_8)).contains("<title>일반 모집 마감 | WON데이 farm-demo</title>");
	}

	@Test
	@DisplayName("준비 POST: 201·no-store·JSON, 현재 principal ID로 위임")
	void prepare() throws Exception {
		given(fixtures.prepare(EMPLOYER)).willReturn(new DemoRecruitmentCloseFixtureService.FixtureResponse(true, 700_101L,
			List.of(new DemoRecruitmentCloseFixtureService.FixtureCase("NORMAL", "기본 마감", 700_201L, LocalDate.parse("2026-12-02"), "OPEN"))));
		var r = call(post("/demo/api/recruitment-close/fixtures"));
		assertThat(r.getStatus()).isEqualTo(201);
		assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
		var json = JSON.readTree(r.getContentAsString(StandardCharsets.UTF_8));
		assertThat(json.get("jobPostingId").asLong()).isEqualTo(700_101L);
		assertThat(json.get("cases").get(0).get("workDate").asString()).isEqualTo("2026-12-02");
		verify(fixtures).prepare(EMPLOYER);
		verifyNoInteractions(queries);
	}

	@Test
	@DisplayName("대기자 추가·새 선정 POST: 200·no-store, 선정 여부 false/true로 위임")
	void roster() throws Exception {
		given(fixtures.changeRoster(EMPLOYER, 700_101L, 700_202L, false)).willReturn(new MutationResponse(true, 700_101L, 700_202L, 800_001L, "PENDING", null));
		given(fixtures.changeRoster(EMPLOYER, 700_101L, 700_202L, true)).willReturn(new MutationResponse(true, 700_101L, 700_202L, 800_002L, "SELECTED", 910_002L));
		var pending = call(post("/demo/api/recruitment-close/fixtures/700101/schedules/700202/pending"));
		assertThat(pending.getStatus()).isEqualTo(200);
		assertThat(pending.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(JSON.readTree(pending.getContentAsString(StandardCharsets.UTF_8)).get("status").asString()).isEqualTo("PENDING");
		var selection = call(post("/demo/api/recruitment-close/fixtures/700101/schedules/700202/selection"));
		assertThat(JSON.readTree(selection.getContentAsString(StandardCharsets.UTF_8)).get("assignmentId").asLong()).isEqualTo(910_002L);
		verify(fixtures).changeRoster(EMPLOYER, 700_101L, 700_202L, false);
		verify(fixtures).changeRoster(EMPLOYER, 700_101L, 700_202L, true);
	}

	@Test
	@DisplayName("저장 이력 GET: 200·no-store, +09:00 시각 문자열·null 현재 연결·지원 연결 필드")
	void history() throws Exception {
		given(queries.find(EMPLOYER, 700_101L, 700_201L)).willReturn(new DemoRecruitmentCloseQueryService.HistoryResponse(700_101L, 700_201L,
			WorkSchedule.Status.CLOSED, null,
			List.of(new DemoRecruitmentCloseQueryService.HistoryItem(901L, EMPLOYER, WorkSchedule.Status.OPEN,
				OffsetDateTime.parse("2026-12-05T12:04:05.123456+09:00"), 2, 1)),
			List.of(new DemoRecruitmentCloseQueryService.ApplicationItem(8004, 14, 2, "NOT_SELECTED", "RECRUITMENT_CLOSED", 901L, null, "NOT_SELECTED"))));
		var r = call(get("/demo/api/recruitment-close/postings/700101/schedules/700201/history"));
		assertThat(r.getStatus()).isEqualTo(200);
		assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
		var json = JSON.readTree(r.getContentAsString(StandardCharsets.UTF_8));
		assertThat(json.get("currentClosureId").isNull()).isTrue();
		assertThat(json.get("items").get(0).get("closedAt").asString()).isEqualTo("2026-12-05T12:04:05.123456+09:00");
		assertThat(json.get("applications").get(0).get("notSelectedReasonCode").asString()).isEqualTo("RECRUITMENT_CLOSED");
		assertThat(json.get("applications").get(0).get("closureId").asLong()).isEqualTo(901L);
		assertThat(json.get("applications").get(0).get("assignmentId").isNull()).isTrue();
		verifyNoInteractions(fixtures);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "01", "abc", "1.5", "9223372036854775808"})
	@DisplayName("경로 ID 오류: 대기자·선정·이력 모두 400, 서비스 미호출")
	void invalidIds(String id) throws Exception {
		error(call(post("/demo/api/recruitment-close/fixtures/{p}/schedules/1/pending", id)), 400, "INVALID_REQUEST");
		error(call(post("/demo/api/recruitment-close/fixtures/1/schedules/{s}/selection", id)), 400, "INVALID_REQUEST");
		error(call(get("/demo/api/recruitment-close/postings/{p}/schedules/1/history", id)), 400, "INVALID_REQUEST");
		verifyNoInteractions(fixtures, queries);
	}

	@Test
	@DisplayName("principal 없음(standalone): 준비·변경·이력 403 EMPLOYER_ROLE_REQUIRED — 실제 체인의 익명 401과 다름")
	void noPrincipal() throws Exception {
		SecurityContextHolder.clearContext();
		error(call(post("/demo/api/recruitment-close/fixtures")), 403, "EMPLOYER_ROLE_REQUIRED");
		error(call(post("/demo/api/recruitment-close/fixtures/1/schedules/2/pending")), 403, "EMPLOYER_ROLE_REQUIRED");
		error(call(get("/demo/api/recruitment-close/postings/1/schedules/2/history")), 403, "EMPLOYER_ROLE_REQUIRED");
		verifyNoInteractions(fixtures, queries);
	}

	@Test
	@DisplayName("오류 매핑: 준비 형식 오류 503·기존 생성기 404·역할 403·DB 장애 503·예상 못한 오류 500, no-store·비노출")
	void errors() throws Exception {
		given(fixtures.prepare(EMPLOYER)).willThrow(RecruitmentCloseException.unavailable());
		error(call(post("/demo/api/recruitment-close/fixtures")), 503, "SERVICE_UNAVAILABLE");
		given(fixtures.changeRoster(anyLong(), anyLong(), anyLong(), anyBoolean()))
			.willThrow(WorkCancellationAllException.missing("DEMO_FIXTURE_NOT_FOUND", "본인의 명단 변경용 시연 일정만 사용할 수 있습니다."));
		error(call(post("/demo/api/recruitment-close/fixtures/1/schedules/2/pending")), 404, "DEMO_FIXTURE_NOT_FOUND");
		given(queries.find(EMPLOYER, 1, 2)).willThrow(new AccessDeniedException(SECRET));
		error(call(get("/demo/api/recruitment-close/postings/1/schedules/2/history")), 403, "EMPLOYER_ROLE_REQUIRED");
		given(queries.find(EMPLOYER, 1, 3)).willThrow(new DataAccessResourceFailureException(SECRET));
		error(call(get("/demo/api/recruitment-close/postings/1/schedules/3/history")), 503, "SERVICE_UNAVAILABLE");
		given(queries.find(EMPLOYER, 1, 4)).willThrow(new IllegalStateException(SECRET));
		error(call(get("/demo/api/recruitment-close/postings/1/schedules/4/history")), 500, "INTERNAL_SERVER_ERROR");
		given(queries.find(EMPLOYER, 1, 5)).willThrow(RecruitmentCloseException.missing("WORK_SCHEDULE_NOT_FOUND", "본인 공고의 일정을 찾을 수 없습니다."));
		error(call(get("/demo/api/recruitment-close/postings/1/schedules/5/history")), 404, "WORK_SCHEDULE_NOT_FOUND");
	}
}
