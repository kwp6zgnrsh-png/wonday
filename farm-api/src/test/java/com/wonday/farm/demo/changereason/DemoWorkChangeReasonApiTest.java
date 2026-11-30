package com.wonday.farm.demo.changereason;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.change.exception.WorkChangeReasonException;
import com.wonday.farm.insurance.exception.InsuranceApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc: 실제 DemoWorkChangeReasonApi + 실제 오류 처리기, 준비 서비스는 mock. 프로필·Security·CSRF는 통과하지 않는다.
@DisplayName("farm-demo CHANGE-04 화면·시연 준비 API (standalone MockMvc)")
class DemoWorkChangeReasonApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String SECRET = "jdbc:mysql://10.0.0.5 password=s3cr3t";
	private final DemoWorkChangeReasonFixtureService service = mock(DemoWorkChangeReasonFixtureService.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new DemoWorkChangeReasonApi(service))
		.setControllerAdvice(new DemoWorkChangeReasonErrorHandler())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();

	@BeforeEach
	void signIn() {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(10L);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}
	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private MockHttpServletResponse prepare() throws Exception { return mvc.perform(post("/demo/api/work-change-reason/fixtures")).andReturn().getResponse(); }
	private static DemoWorkChangeReasonFixtureService.FixtureResponse result(boolean created) {
		return new DemoWorkChangeReasonFixtureService.FixtureResponse(created, 4301L, 123L, List.of(
			new DemoWorkChangeReasonFixtureService.FixtureCase("CANCELLED", "취소 기록 · 사유 보완·동일 내용·409", 7001L, 301L, "CANCELLED"),
			new DemoWorkChangeReasonFixtureService.FixtureCase("EARLY_ENDED", "과거 조기 종료 · 기한 없이 사유 보완", 7002L, 302L, "EARLY_ENDED"),
			new DemoWorkChangeReasonFixtureService.FixtureCase("NO_CHANGE", "변경 기록 없음 · 조회 404", 7003L, 303L, "CONFIRMED")));
	}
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
	@DisplayName("화면 GET: HTML·no-store, 준비 서비스 미호출")
	void page() throws Exception {
		var response = mvc.perform(get("/demo/work-change-reason")).andReturn().getResponse();
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(response.getContentType()).startsWith("text/html");
		assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("<script>", "변경 결과 조회 · 사유 보완");
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("신규 201·재사용 200, no-store, 세션 회원 ID 전달, 응답 필드")
	void createdAndReused() throws Exception {
		given(service.prepare(10L)).willReturn(result(true));
		var created = prepare();
		assertThat(created.getStatus()).isEqualTo(201);
		assertThat(created.getHeader("Cache-Control")).isEqualTo("no-store");
		var json = JSON.readTree(created.getContentAsString(StandardCharsets.UTF_8));
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("created", "jobPostingId", "workerId", "cases");
		assertThat(json.get("created").asBoolean()).isTrue();
		assertThat(json.get("jobPostingId").asLong()).isEqualTo(4301L);
		assertThat(json.get("workerId").asLong()).isEqualTo(123L);
		assertThat(json.get("cases")).hasSize(3);
		var item = json.get("cases").get(0);
		assertThat(item.propertyNames()).containsExactlyInAnyOrder("scenario", "label", "assignmentId", "workScheduleId", "workStatus");
		assertThat(item.get("assignmentId").asLong()).isEqualTo(7001L);
		assertThat(json.get("cases").get(2).get("workStatus").asString()).isEqualTo("CONFIRMED");
		given(service.prepare(10L)).willReturn(result(false));
		var reused = prepare();
		assertThat(reused.getStatus()).isEqualTo(200);
		assertThat(reused.getHeader("Cache-Control")).isEqualTo("no-store");
	}

	@Test
	@DisplayName("403·409·503·500 실패를 성공으로 표시하지 않음, 내부 메시지 미노출")
	void failures() throws Exception {
		willThrow(new AccessDeniedException(SECRET)).given(service).prepare(anyLong());
		error(prepare(), 403, "EMPLOYER_ROLE_REQUIRED");
		willThrow(new WorkChangeReasonException(HttpStatus.CONFLICT, "DEMO_ACCOUNT_UNAVAILABLE", "farm-demo의 demo-worker 계정을 확인해 주세요."))
			.given(service).prepare(anyLong());
		error(prepare(), 409, "DEMO_ACCOUNT_UNAVAILABLE");
		willThrow(WorkChangeReasonException.unavailable()).given(service).prepare(anyLong());
		error(prepare(), 503, "SERVICE_UNAVAILABLE");
		willThrow(InsuranceApiException.unavailable()).given(service).prepare(anyLong());
		error(prepare(), 503, "SERVICE_UNAVAILABLE");
		willThrow(new DataAccessResourceFailureException(SECRET)).given(service).prepare(anyLong());
		error(prepare(), 503, "SERVICE_UNAVAILABLE");
		willThrow(new CannotCreateTransactionException(SECRET)).given(service).prepare(anyLong());
		error(prepare(), 503, "SERVICE_UNAVAILABLE");
		willThrow(new IllegalStateException(SECRET)).given(service).prepare(anyLong());
		error(prepare(), 500, "INTERNAL_SERVER_ERROR");
		SecurityContextHolder.clearContext();
		error(prepare(), 403, "EMPLOYER_ROLE_REQUIRED");
	}
}
