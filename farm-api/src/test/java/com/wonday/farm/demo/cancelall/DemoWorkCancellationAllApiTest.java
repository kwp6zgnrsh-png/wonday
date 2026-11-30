package com.wonday.farm.demo.cancelall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.insurance.exception.InsuranceApiException;
import com.wonday.farm.work.exception.WorkSelectionException;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc: 실제 DemoWorkCancellationAllApi + 실제 오류 처리기, 준비 서비스는 mock. 프로필·Security·CSRF는 통과하지 않는다.
@DisplayName("farm-demo CHANGE-05 화면·시연 준비·명단 변경 API (standalone MockMvc)")
class DemoWorkCancellationAllApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String SECRET = "jdbc:mysql://10.0.0.5 password=s3cr3t";
	private final DemoWorkCancellationAllFixtureService service = mock(DemoWorkCancellationAllFixtureService.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new DemoWorkCancellationAllApi(service))
		.setControllerAdvice(new DemoWorkCancellationAllErrorHandler())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();

	@BeforeEach
	void signIn() {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(10L);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}
	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private MockHttpServletResponse call(String path) throws Exception { return mvc.perform(post(path)).andReturn().getResponse(); }
	private static void error(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		var text = response.getContentAsString(StandardCharsets.UTF_8);
		var json = JSON.readTree(text);
		assertThat(json.get("code").asString()).isEqualTo(code);
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("code", "message");
		assertThat(text).doesNotContain("s3cr3t", "jdbc:", "Exception");
	}

	@Test
	@DisplayName("화면 GET: HTML·no-store, 서비스 미호출")
	void page() throws Exception {
		var response = mvc.perform(get("/demo/work-cancel-all")).andReturn().getResponse();
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(response.getContentType()).startsWith("text/html");
		assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("날짜 전체 작업 취소", "<script>");
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("준비 201·no-store·다섯 사례 JSON, 세션 회원 ID 전달")
	void prepare() throws Exception {
		var cases = List.of("NORMAL", "TARGET_CHANGED", "EMPTY", "ALL_CANCELLED", "STARTED").stream()
			.map(s -> new DemoWorkCancellationAllFixtureService.FixtureCase(s, s + " 라벨", 500 + s.length(), LocalDate.parse("2026-11-30"), "OPEN")).toList();
		given(service.prepare(10L)).willReturn(new DemoWorkCancellationAllFixtureService.FixtureResponse(true, 4501, cases));
		var response = call("/demo/api/work-cancel-all/fixtures");
		assertThat(response.getStatus()).isEqualTo(201);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		var json = JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
		assertThat(json.get("cases")).hasSize(5);
		assertThat(json.get("cases").get(0).get("workDate").asString()).isEqualTo("2026-11-30");
		assertThat(json.get("cases").get(0).propertyNames()).containsExactlyInAnyOrder("scenario", "label", "workScheduleId", "workDate", "recruitmentStatus");
	}

	@Test
	@DisplayName("명단 변경 pending·selection: 200·no-store, select 플래그 구분")
	void roster() throws Exception {
		given(service.changeRoster(10L, 4501L, 502L, false)).willReturn(new DemoWorkCancellationAllFixtureService.MutationResponse(true, 4501, 502, 1001, "PENDING", null));
		given(service.changeRoster(10L, 4501L, 502L, true)).willReturn(new DemoWorkCancellationAllFixtureService.MutationResponse(true, 4501, 502, 1001, "SELECTED", 7101L));
		var pending = call("/demo/api/work-cancel-all/fixtures/4501/schedules/502/pending");
		assertThat(pending.getStatus()).isEqualTo(200);
		assertThat(pending.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(JSON.readTree(pending.getContentAsString(StandardCharsets.UTF_8)).get("assignmentId").isNull()).isTrue();
		var selected = call("/demo/api/work-cancel-all/fixtures/4501/schedules/502/selection");
		assertThat(JSON.readTree(selected.getContentAsString(StandardCharsets.UTF_8)).get("assignmentId").asLong()).isEqualTo(7101);
		verify(service).changeRoster(10L, 4501L, 502L, false);
		verify(service).changeRoster(10L, 4501L, 502L, true);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "01", "-1", "abc", "9223372036854775808"})
	@DisplayName("명단 변경 경로 ID 오류 400, 서비스 미호출")
	void invalidIds(String id) throws Exception {
		error(call("/demo/api/work-cancel-all/fixtures/" + id + "/schedules/502/pending"), 400, "INVALID_REQUEST");
		error(call("/demo/api/work-cancel-all/fixtures/4501/schedules/" + id + "/selection"), 400, "INVALID_REQUEST");
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("오류 변환: 403·404·409·선정 오류·503·500, 세션 없음 403, 내부 메시지 미노출")
	void failures() throws Exception {
		willThrow(new AccessDeniedException(SECRET)).given(service).prepare(anyLong());
		error(call("/demo/api/work-cancel-all/fixtures"), 403, "EMPLOYER_ROLE_REQUIRED");
		willThrow(WorkCancellationAllException.conflict("DEMO_ACCOUNT_UNAVAILABLE", "시연 근로자 계정의 등록·역할을 확인해 주세요.")).given(service).prepare(anyLong());
		error(call("/demo/api/work-cancel-all/fixtures"), 409, "DEMO_ACCOUNT_UNAVAILABLE");
		willThrow(WorkCancellationAllException.unavailable()).given(service).prepare(anyLong());
		error(call("/demo/api/work-cancel-all/fixtures"), 503, "SERVICE_UNAVAILABLE");
		willThrow(InsuranceApiException.unavailable()).given(service).prepare(anyLong());
		error(call("/demo/api/work-cancel-all/fixtures"), 503, "SERVICE_UNAVAILABLE");
		willThrow(new DataAccessResourceFailureException(SECRET)).given(service).prepare(anyLong());
		error(call("/demo/api/work-cancel-all/fixtures"), 503, "SERVICE_UNAVAILABLE");
		willThrow(new CannotCreateTransactionException(SECRET)).given(service).prepare(anyLong());
		error(call("/demo/api/work-cancel-all/fixtures"), 503, "SERVICE_UNAVAILABLE");
		willThrow(new IllegalStateException(SECRET)).given(service).prepare(anyLong());
		error(call("/demo/api/work-cancel-all/fixtures"), 500, "INTERNAL_SERVER_ERROR");

		willThrow(WorkCancellationAllException.missing("DEMO_FIXTURE_NOT_FOUND", "본인의 명단 변경용 시연 일정만 사용할 수 있습니다."))
			.given(service).changeRoster(anyLong(), anyLong(), anyLong(), anyBoolean());
		error(call("/demo/api/work-cancel-all/fixtures/4501/schedules/502/pending"), 404, "DEMO_FIXTURE_NOT_FOUND");
		willThrow(WorkCancellationAllException.conflict("DEMO_ROSTER_NOT_EDITABLE", "명단 변경 사례가 이미 종료되었습니다."))
			.given(service).changeRoster(anyLong(), anyLong(), anyLong(), anyBoolean());
		error(call("/demo/api/work-cancel-all/fixtures/4501/schedules/502/pending"), 409, "DEMO_ROSTER_NOT_EDITABLE");
		willThrow(WorkSelectionException.conflict("WORK_SELECTION_CONFLICT", "선정 조건을 확인해 주세요."))
			.given(service).changeRoster(anyLong(), anyLong(), anyLong(), anyBoolean());
		error(call("/demo/api/work-cancel-all/fixtures/4501/schedules/502/selection"), 409, "WORK_SELECTION_CONFLICT");

		SecurityContextHolder.clearContext();
		error(call("/demo/api/work-cancel-all/fixtures"), 403, "EMPLOYER_ROLE_REQUIRED");
		error(call("/demo/api/work-cancel-all/fixtures/4501/schedules/502/pending"), 403, "EMPLOYER_ROLE_REQUIRED");
	}
}
