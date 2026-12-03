package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.WorkerJobPostingsResponse;
import com.wonday.farm.job.exception.WorkerJobPostingErrorHandler;
import com.wonday.farm.job.service.JobPostingSearch;
import com.wonday.farm.job.service.WorkerJobPostingQueryService;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import com.wonday.farm.reference.SearchRegionCatalog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

// 검색 파라미터 해석과 검색 선택지 API 단위 테스트(검증자 작성, 2026-12-03). 서비스·저장소는 mock이다.
@DisplayName("공고 검색 파라미터·선택지 API")
class WorkerJobPostingSearchApiTest {
	private final WorkerJobPostingQueryService service = mock(WorkerJobPostingQueryService.class);
	private final MemberRepository members = mock(MemberRepository.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkerJobPostingApi(service))
		.setControllerAdvice(new WorkerJobPostingErrorHandler())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
	private final FarmPrincipal principal = mock(FarmPrincipal.class);

	@BeforeEach
	void signedIn() {
		given(principal.memberId()).willReturn(5L);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
		var empty = new WorkerJobPostingsResponse(List.of(), 0, 20, false);
		given(service.list(anyLong(), anyInt(), anyInt())).willReturn(empty);
		given(service.list(anyLong(), anyInt(), anyInt(), any())).willReturn(empty);
	}

	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private static MockHttpServletRequestBuilder list() { return get("/api/job-postings"); }
	private MockHttpServletResponse perform(MockHttpServletRequestBuilder request) throws Exception { return mvc.perform(request).andReturn().getResponse(); }

	@Test
	@DisplayName("반복 파라미터 전체를 해석해 로그인한 회원과 함께 전달한다")
	void bindsEverything() throws Exception {
		var r = perform(list().param("page", "2").param("size", "50").param("regions", "41", "11110").param("cropCodes", "A", "B")
			.param("workGroupIds", "OPEN_FIELD_HARVEST", "FACILITY_HARVEST").param("dates", "2026-12-20", "2026-12-21")
			.param("startTime", "09:00").param("endTime", "18:00").param("q", " 사과%  A_b ").param("workerId", "99"));

		assertThat(r.getStatus()).isEqualTo(200);
		var captor = ArgumentCaptor.forClass(JobPostingSearch.class);
		verify(service).list(eq(5L), eq(2), eq(50), captor.capture());
		var s = captor.getValue();
		assertThat(s.regions()).containsExactlyInAnyOrder("41", "11110");
		assertThat(s.cropCodes()).containsExactlyInAnyOrder("A", "B");
		assertThat(s.workGroupIds()).containsExactlyInAnyOrder("OPEN_FIELD_HARVEST", "FACILITY_HARVEST");
		assertThat(s.dates()).containsExactlyInAnyOrder(LocalDate.parse("2026-12-20"), LocalDate.parse("2026-12-21"));
		assertThat(s.startTime()).isEqualTo(LocalTime.of(9, 0));
		assertThat(s.endTime()).isEqualTo(LocalTime.of(18, 0));
		assertThat(s.words()).containsExactly("사과%", "a_b");
	}

	@Test
	@DisplayName("검색어의 쉼표는 나누지 않는다")
	void commaInQuery() throws Exception {
		perform(list().param("q", "사과,배"));
		var captor = ArgumentCaptor.forClass(JobPostingSearch.class);
		verify(service).list(eq(5L), eq(0), eq(20), captor.capture());
		assertThat(captor.getValue().words()).containsExactly("사과,배");
	}

	@Test
	@DisplayName("빈 검색어·빈 시간은 조건 없음으로 기존 조회를 쓴다")
	void blankIsInactive() throws Exception {
		perform(list().param("q", "   ").param("startTime", "").param("endTime", ""));
		verify(service).list(5L, 0, 20);
	}

	@ParameterizedTest
	@CsvSource({"regions,99999", "regions,4", "cropCodes,A-1", "workGroupIds,0058", "dates,2026-02-30", "startTime,24:00", "endTime,9:00"})
	@DisplayName("잘못된 값은 400 INVALID_SEARCH와 항목 이름을 돌려주고 서비스를 부르지 않는다")
	void invalid(String field, String value) throws Exception {
		var r = perform(list().param(field, value));
		assertThat(r.getStatus()).isEqualTo(400);
		var body = JsonMapper.builder().build().readTree(r.getContentAsString(StandardCharsets.UTF_8));
		assertThat(body.get("code").asString()).isEqualTo("INVALID_SEARCH");
		assertThat(body.get("field").asString()).isEqualTo(field);
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("시간 역전·검색어 제한 초과도 400")
	void invalidCombination() throws Exception {
		assertThat(perform(list().param("startTime", "10:00").param("endTime", "10:00")).getStatus()).isEqualTo(400);
		assertThat(perform(list().param("q", "a b c d e f g h i j k")).getStatus()).isEqualTo(400);
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("선택지는 근로자·고용주에게 공식 지역과 품목을 저장 금지로 준다")
	void options() {
		for (var role : List.of(MemberRole.WORKER, MemberRole.EMPLOYER)) {
			given(members.findById(5L)).willReturn(Optional.of(new Member("m", "h", "n", role)));
			var r = new JobSearchOptionsApi(members, new AgriculturalCodeCatalog()).options(principal);
			assertThat(r.getHeaders().getCacheControl()).contains("no-store");
			assertThat(r.getBody().districts()).isEqualTo(SearchRegionCatalog.districts()).isNotEmpty();
			assertThat(r.getBody().crops()).isNotEmpty();
		}
	}

	@Test
	@DisplayName("회원이 없거나 알 수 없는 역할이면 선택지를 주지 않는다")
	void optionsDenied() {
		given(members.findById(5L)).willReturn(Optional.empty());
		var api = new JobSearchOptionsApi(members, new AgriculturalCodeCatalog());
		assertThatThrownBy(() -> api.options(principal)).isInstanceOf(AccessDeniedException.class);
		var unknown = new Member("m", "h", "n", MemberRole.WORKER);
		ReflectionTestUtils.setField(unknown, "role", "ADMIN");
		given(members.findById(5L)).willReturn(Optional.of(unknown));
		assertThatThrownBy(() -> api.options(principal)).isInstanceOf(AccessDeniedException.class);
	}

    @Test void oversizedSearchIs400AndDoesNotCallService() throws Exception {
        var dates = java.util.stream.IntStream.range(0,366).mapToObj(i -> LocalDate.of(2026,1,1).plusDays(i).toString()).toArray(String[]::new);
        var crops = java.util.stream.IntStream.range(0,100).mapToObj(i -> "C"+i).toArray(String[]::new);
        var response = perform(list().param("dates",dates).param("cropCodes",crops));
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("INVALID_SEARCH", "search");
        verifyNoInteractions(service);
    }
    @Test void oversizedRawQueryIs400BeforeService() throws Exception {
        var response = perform(get(java.net.URI.create("/api/job-postings?q=" + "a".repeat(4100))));
        assertThat(response.getStatus()).isEqualTo(400);
        verifyNoInteractions(service);
    }

    // PR #126 P2 재검증 보강(검증자 작성, 2026-12-03).
    private static void assertTooLarge(MockHttpServletResponse response) throws Exception {
        var body = JsonMapper.builder().build().readTree(response.getContentAsString(StandardCharsets.UTF_8));
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(body.get("code").asString()).isEqualTo("INVALID_SEARCH"); assertThat(body.get("field").asString()).isEqualTo("search");
    }
    @Test void rawBoundaryIsAcceptedAndOneByteMoreIsRejectedWithSearchField() throws Exception {
        String path = "/api/job-postings", padding = "a".repeat(4096 - path.length() - "?ignored=".length());
        assertThat(perform(get(java.net.URI.create(path + "?ignored=" + padding))).getStatus()).isEqualTo(200);
        verify(service).list(5L, 0, 20);
        org.mockito.Mockito.clearInvocations(service);
        assertTooLarge(perform(get(java.net.URI.create(path + "?ignored=" + padding + "a"))));
        verifyNoInteractions(service);
    }
    @Test void normalizedSizeReservesLongestPathEvenWhenRawRequestIsShorter() throws Exception {
        var days = java.util.stream.IntStream.range(0, 239).mapToObj(i -> LocalDate.of(2026, 1, 1).plusDays(i)).map(d -> "dates=" + d).collect(java.util.stream.Collectors.joining("&"));
        var uri = "/api/job-postings?" + days;
        assertThat(uri.length()).isLessThan(4096);
        assertTooLarge(perform(get(java.net.URI.create(uri))));
        verifyNoInteractions(service);
    }
    @Test void searchAtLimitStillReachesServiceOnLastPage() throws Exception {
        var days = java.util.stream.IntStream.range(0, 230).mapToObj(i -> LocalDate.of(2026, 1, 1).plusDays(i)).map(d -> "dates=" + d).collect(java.util.stream.Collectors.joining("&"));
        assertThat(perform(get(java.net.URI.create("/api/job-postings?page=2147483647&size=100&" + days))).getStatus()).isEqualTo(200);
        verify(service).list(eq(5L), eq(Integer.MAX_VALUE), eq(100), any());
    }
    @Test void encodedKoreanRawQueryCountsPercentBytes() throws Exception {
        assertTooLarge(perform(get(java.net.URI.create("/api/job-postings?q=" + "%EA%B0%80".repeat(460)))));
        verifyNoInteractions(service);
    }
    // 정적 확인만 한다. 실제 HTTP 검사는 실행하지 않는다.
    @Test void httpBoundaryTestIsTaggedIntegration() {
        assertThat(JobSearchRequestSizeHttpTest.class.getAnnotation(org.junit.jupiter.api.Tag.class).value()).isEqualTo("integration");
    }
}
