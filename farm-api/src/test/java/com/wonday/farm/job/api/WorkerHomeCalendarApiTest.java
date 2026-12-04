package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.exception.WorkerJobPostingErrorHandler;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import com.wonday.farm.job.service.JobPostingSearch;
import com.wonday.farm.job.service.WorkerJobPostingQueryService;
import com.wonday.farm.job.service.WorkerJobPostingQueryService.CalendarDay;
import com.wonday.farm.job.service.WorkerJobPostingQueryService.CalendarMonth;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

// 근로자 홈 캘린더 API 단위 테스트(검증자 작성, 2026-12-04). standalone MockMvc + 서비스 mock.
// 실제 Security 체인(WORKER 역할 403, 익명 401)·프록시 경로는 이 테스트에 없다.
@DisplayName("근로자 홈 캘린더 API (standalone MockMvc, 서비스 mock)")
class WorkerHomeCalendarApiTest {
	private final WorkerJobPostingQueryService service = mock(WorkerJobPostingQueryService.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkerJobPostingApi(service))
		.setControllerAdvice(new WorkerJobPostingErrorHandler())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
	private final FarmPrincipal principal = mock(FarmPrincipal.class);
	private static final CalendarMonth MONTH = new CalendarMonth("2026-12", OffsetDateTime.parse("2026-12-10T00:00:00Z"),
		List.of(new CalendarDay(LocalDate.parse("2026-12-01"), 0), new CalendarDay(LocalDate.parse("2026-12-02"), 3)), 2);

	@BeforeEach
	void signedIn() {
		given(principal.memberId()).willReturn(5L);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
		given(service.calendar(anyLong(), anyString(), any())).willReturn(MONTH);
	}

	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private MockHttpServletResponse perform(MockHttpServletRequestBuilder r) throws Exception { return mvc.perform(r).andReturn().getResponse(); }

	private JobPostingSearch passed() {
		var captor = ArgumentCaptor.forClass(JobPostingSearch.class);
		verify(service).calendar(eq(5L), eq("2026-12"), captor.capture());
		return captor.getValue();
	}

	@Test
	@DisplayName("로그인 회원 ID·월·정리된 지역(시도 전체가 하위 포함)·품목·작업군만 전달, no-store")
	void passesConditions() throws Exception {
		var r = perform(get("/api/job-postings/calendar").param("month", "2026-12").param("regions", "41", "41110", "11")
			.param("cropCodes", "A1", "B2").param("workGroupIds", "OPEN_FIELD_HARVEST"));
		assertThat(r.getStatus()).isEqualTo(200);
		assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
		var s = passed();
		assertThat(s.regions()).isEqualTo(Set.of("41", "11"));
		assertThat(s.cropCodes()).isEqualTo(Set.of("A1", "B2"));
		assertThat(s.workGroupIds()).isEqualTo(Set.of("OPEN_FIELD_HARVEST"));
		assertThat(s.dates()).isEmpty(); assertThat(s.startTime()).isNull(); assertThat(s.endTime()).isNull(); assertThat(s.words()).isEmpty();
		var body = r.getContentAsString(StandardCharsets.UTF_8);
		assertThat(body).contains("\"month\":\"2026-12\"").contains("\"postingCount\":2").contains("\"workDate\":\"2026-12-02\"");
	}

	@Test
	@DisplayName("지역 미선택은 지역 조건 없음(전체), 상세 경로로 오인하지 않음")
	void noRegion() throws Exception {
		assertThat(perform(get("/api/job-postings/calendar").param("month", "2026-12")).getStatus()).isEqualTo(200);
		assertThat(passed().regions()).isEmpty();
		verify(service, never()).detail(anyLong(), anyLong());
	}

	@Test
	@DisplayName("월 날짜·시간·검색어 파라미터를 보내도 캘린더 집계 조건에 섞지 않음")
	void ignoresListOnlyParams() throws Exception {
		perform(get("/api/job-postings/calendar").param("month", "2026-12").param("dates", "2026-12-20").param("startTime", "09:00").param("q", "사과"));
		var s = passed();
		assertThat(s.dates()).isEmpty(); assertThat(s.startTime()).isNull(); assertThat(s.words()).isEmpty();
	}

	@Test
	@DisplayName("인코딩된 요청 주소가 4096바이트를 넘으면 400 INVALID_SEARCH(search), 서비스 호출 없음")
	void tooLarge() throws Exception {
		var b = get("/api/job-postings/calendar").param("month", "2026-12");
		var url = new StringBuilder("/api/job-postings/calendar?month=2026-12");
		while (url.length() <= 4096) url.append("&cropCodes=A").append(url.length());
		var r = perform(get(url.toString()));
		assertThat(r.getStatus()).isEqualTo(400);
		assertThat(r.getContentAsString(StandardCharsets.UTF_8)).contains("INVALID_SEARCH").contains("search");
		verify(service, never()).calendar(anyLong(), anyString(), any());
		assertThat(b).isNotNull();
	}

	@Test
	@DisplayName("모르는 지역 코드·월 누락은 400, 서비스 호출 없음")
	void badRequest() throws Exception {
		assertThat(perform(get("/api/job-postings/calendar").param("month", "2026-12").param("regions", "99")).getStatus()).isEqualTo(400);
		assertThat(perform(get("/api/job-postings/calendar")).getStatus()).isEqualTo(400);
		verify(service, never()).calendar(anyLong(), anyString(), any());
	}

	@Test
	@DisplayName("서비스의 잘못된 월 오류는 400 JSON(code·field)으로 전달")
	void serviceError() throws Exception {
		given(service.calendar(anyLong(), eq("2026-13"), any())).willThrow(new WorkerJobPostingException(HttpStatus.BAD_REQUEST, "INVALID_SEARCH", "조회할 연월을 확인해 주세요.", "month"));
		var r = perform(get("/api/job-postings/calendar").param("month", "2026-13"));
		assertThat(r.getStatus()).isEqualTo(400);
		assertThat(r.getContentAsString(StandardCharsets.UTF_8)).contains("INVALID_SEARCH").contains("month");
	}
}
