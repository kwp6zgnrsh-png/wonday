package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.MyJobPostingsResponse;
import com.wonday.farm.job.dto.WorkerJobPostingResponse;
import com.wonday.farm.job.dto.WorkerJobPostingsResponse;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.exception.WorkerJobPostingErrorHandler;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import com.wonday.farm.job.service.JobPostingQueryService;
import com.wonday.farm.job.service.WorkerJobPostingQueryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

// 조회 계약 advice의 Spring MVC 적용 단위 테스트(검증자 작성, 2026-12-01, PR P2-1 재검증).
// standalone MockMvc에 실제 WorkerJobPostingApi·MyJobPostingApi·WorkerJobPostingErrorHandler·JobPostingReadContractAdvice와
// 기본 JSON 변환기를 등록한다. 서비스는 모의 객체이며 DB·Security 필터·세션·실제 구버전 브라우저는 사용하지 않는다.
class JobPostingReadContractMvcTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String HEADER = JobPostingReadContractAdvice.HEADER;

	private final WorkerJobPostingQueryService workers = mock(WorkerJobPostingQueryService.class);
	private final JobPostingQueryService employers = mock(JobPostingQueryService.class);
	private final MockMvc mvc = MockMvcBuilders
		.standaloneSetup(new WorkerJobPostingApi(workers), new MyJobPostingApi(employers), new OtherApi())
		.setControllerAdvice(new WorkerJobPostingErrorHandler(), new JobPostingReadContractAdvice())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
		.build();

	// 같은 DTO를 돌려주는 관계없는 컨트롤러: advice 적용 범위 밖이어야 한다.
	@RestController
	static class OtherApi {
		@GetMapping(value = "/api/other-postings", produces = "application/json;charset=UTF-8")
		WorkerJobPostingResponse other() { return detail(null); }
	}

	@BeforeEach
	void signedIn() {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(5L);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}

	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	@Test
	void workerListLegacyKeepsBothPostingsAndEveryOtherFieldVersionTwoKeepsNull() throws Exception {
		given(workers.list(5L, 0, 20)).willReturn(new WorkerJobPostingsResponse(List.of(listItem(1, null), listItem(2, "0058")), 0, 20, true));

		var legacy = perform(get("/api/job-postings"));
		var modern = perform(get("/api/job-postings").header(HEADER, "2"));

		assertContractHeaders(legacy, "1");
		assertContractHeaders(modern, "2");
		JsonNode old = body(legacy), now = body(modern);
		assertThat(old.get("jobPostings")).hasSize(2);
		assertLegacyEmpty(old.get("jobPostings").get(0));
		assertThat(old.get("jobPostings").get(1).get("workTypeCode").asString()).isEqualTo("0058");
		assertThat(old.get("jobPostings").get(1).get("workTypeName").asString()).isEqualTo("수확");
		assertThat(now.get("jobPostings").get(0).get("workTypeCode").isNull()).isTrue();
		assertThat(now.get("jobPostings").get(0).get("workTypeName").isNull()).isTrue();
		assertOnlyWorkTypeDiffers(old, now, "jobPostings");
		assertThat(old.get("hasNext").asBoolean()).isTrue();
	}

	@Test
	void workerDetailLegacyAndVersionTwo() throws Exception {
		given(workers.detail(5L, 7L)).willReturn(detail(null));

		var legacy = perform(get("/api/job-postings/7"));
		var modern = perform(get("/api/job-postings/7").header(HEADER, "2"));

		assertContractHeaders(legacy, "1");
		assertContractHeaders(modern, "2");
		assertLegacyEmpty(body(legacy));
		assertThat(body(modern).get("workTypeCode").isNull()).isTrue();
		ObjectNode a = (ObjectNode) body(legacy), b = (ObjectNode) body(modern);
		a.remove(List.of("workTypeCode", "workTypeName")); b.remove(List.of("workTypeCode", "workTypeName"));
		assertThat(a).isEqualTo(b);
		assertThat(a.get("schedules")).hasSize(1);
		assertThat(a.get("workGroupId").asString()).isEqualTo("OPEN_FIELD_HARVEST");
	}

	@Test
	void employerMineLegacyKeepsSummaryAndSchedulesVersionTwoKeepsNull() throws Exception {
		given(employers.findMine(5L)).willReturn(new MyJobPostingsResponse(List.of(mine(1, null), mine(2, "0058")),
			new MyJobPostingsResponse.Summary(2, 1, 4, 3), OffsetDateTime.parse("2026-12-01T00:00:00Z")));

		var legacy = perform(get("/api/job-postings/mine"));
		var modern = perform(get("/api/job-postings/mine").header(HEADER, "2"));

		assertContractHeaders(legacy, "1");
		assertContractHeaders(modern, "2");
		JsonNode old = body(legacy), now = body(modern);
		assertLegacyEmpty(old.get("jobPostings").get(0));
		assertThat(old.get("jobPostings").get(1).get("workTypeCode").asString()).isEqualTo("0058");
		assertThat(now.get("jobPostings").get(0).get("workTypeCode").isNull()).isTrue();
		assertOnlyWorkTypeDiffers(old, now, "jobPostings");
		assertThat(old.get("summary")).isEqualTo(now.get("summary"));
		assertThat(old.get("summary").get("pendingCount").asLong()).isEqualTo(3);
	}

	@Test
	void unknownVersionUsesLegacyContract() throws Exception {
		given(workers.detail(5L, 7L)).willReturn(detail(null));
		for (String version : new String[] {"1", "3", " 2", ""}) {
			var response = perform(get("/api/job-postings/7").header(HEADER, version));
			assertContractHeaders(response, "1");
			assertLegacyEmpty(body(response));
		}
	}

	@Test
	void errorResponsesAndOtherApisAreNotTransformed() throws Exception {
		given(workers.detail(5L, 999L)).willThrow(new WorkerJobPostingException(HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND",
			"공고를 찾을 수 없습니다.", null));

		var error = perform(get("/api/job-postings/999"));
		assertThat(error.getStatus()).isEqualTo(404);
		assertThat(body(error).get("code").asString()).isEqualTo("JOB_POSTING_NOT_FOUND");
		assertThat(body(error).has("workTypeCode")).isFalse();
		assertThat(error.getHeader(HEADER)).isNull();
		assertThat(error.getHeaders("Vary")).doesNotContain(HEADER);

		var other = perform(get("/api/other-postings"));
		assertThat(other.getStatus()).isEqualTo(200);
		assertThat(body(other).get("workTypeCode").isNull()).as("다른 API는 null 유지").isTrue();
		assertThat(other.getHeader(HEADER)).isNull();
	}

	// main 통합 재검증 보완(검증자 추가, 2026-12-02): 서버의 근무 시작 판단(beforeStart)은 이전 계약 변환과 버전 2에서 모두 값 그대로 전달된다.
	@Test
	void workerDetailKeepsServerBeforeStartInLegacyAndVersionTwo() throws Exception {
		WorkerJobPostingResponse p = detail(null);
		var s = p.schedules().getFirst();
		var started = new WorkerJobPostingResponse(p.jobPostingId(), p.title(), p.description(), p.workLocation(), p.cropCode(), p.cropName(),
			p.workTypeCode(), p.workTypeName(), p.timeZone(), p.headcount(), p.dailyWage(), List.of(new WorkerJobPostingResponse.Schedule(
				s.workScheduleId(), s.workDate(), s.plannedStartAt(), s.plannedEndAt(), s.breakStartAt(), s.breakEndAt(), s.status(),
				s.termsVersion(), s.confirmedCount(), s.remainingSlots(), s.canApply(), s.unavailableReason(), false)),
			p.latitude(), p.longitude(), p.workGroupId());
		given(workers.detail(5L, 7L)).willReturn(p, p, started, started);

		for (boolean expected : new boolean[] {true, false}) {
			var legacy = perform(get("/api/job-postings/7"));
			var modern = perform(get("/api/job-postings/7").header(HEADER, "2"));
			assertContractHeaders(legacy, "1");
			assertContractHeaders(modern, "2");
			for (JsonNode schedule : List.of(body(legacy).get("schedules").get(0), body(modern).get("schedules").get(0))) {
				assertThat(schedule.get("beforeStart").isBoolean()).as("beforeStart는 boolean").isTrue();
				assertThat(schedule.get("beforeStart").booleanValue()).isEqualTo(expected);
			}
		}
	}
	private MockHttpServletResponse perform(RequestBuilder request) throws Exception {
		return mvc.perform(request).andReturn().getResponse();
	}
	private static JsonNode body(MockHttpServletResponse response) throws Exception {
		return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
	}
	private static void assertContractHeaders(MockHttpServletResponse response, String version) {
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader(HEADER)).isEqualTo(version);
		assertThat(String.join(",", response.getHeaders("Vary"))).contains(HEADER);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
	}
	private static void assertLegacyEmpty(JsonNode posting) {
		assertThat(posting.get("workTypeCode").isString()).isTrue();
		assertThat(posting.get("workTypeCode").asString()).isEmpty();
		assertThat(posting.get("workTypeName").asString()).isEqualTo("작업형태 미지정");
		assertThat(posting.get("workGroupId").asString()).as("작업군은 그대로, 작업형태 추론 없음").isEqualTo("OPEN_FIELD_HARVEST");
	}
	// 이전 계약과 버전 2 응답은 null 작업형태 항목의 두 필드만 다르고, 나머지 필드·기존 코드 항목은 모두 같다.
	private static void assertOnlyWorkTypeDiffers(JsonNode old, JsonNode now, String array) {
		assertThat(old.get(array)).hasSameSizeAs(now.get(array));
		for (int i = 0; i < old.get(array).size(); i++) {
			ObjectNode a = (ObjectNode) old.get(array).get(i).deepCopy(), b = (ObjectNode) now.get(array).get(i).deepCopy();
			if (b.get("workTypeCode").isNull()) { a.remove(List.of("workTypeCode", "workTypeName")); b.remove(List.of("workTypeCode", "workTypeName")); }
			assertThat(a).as(array + "[" + i + "]").isEqualTo(b);
		}
	}

	private static WorkerJobPostingsResponse.Posting listItem(long id, String code) {
		return new WorkerJobPostingsResponse.Posting(id, "공고 " + id, "경기 이천", "FC01", "사과", code, code == null ? null : "수확",
			3, 120000 + id, List.of(LocalDate.of(2026, 12, 20)),
			List.of(new WorkerJobPostingsResponse.RecruitingSchedule(10 + id, LocalDate.of(2026, 12, 20), 1, 2, true, null)),
			new BigDecimal("37.1"), new BigDecimal("127.1"), "OPEN_FIELD_HARVEST");
	}
	static WorkerJobPostingResponse detail(String code) {
		return new WorkerJobPostingResponse(7, "공고 7", "설명", "경기 이천", "FC01", "사과", code, code == null ? null : "수확", "GMT+9",
			3, 120000, List.of(new WorkerJobPostingResponse.Schedule(71, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 20).atTime(8, 0),
				LocalDate.of(2026, 12, 20).atTime(17, 0), null, null, WorkSchedule.Status.OPEN, 1, 1, 2, true, null, true)),
			new BigDecimal("37.1"), new BigDecimal("127.1"), "OPEN_FIELD_HARVEST");
	}
	private static MyJobPostingsResponse.Posting mine(long id, String code) {
		return new MyJobPostingsResponse.Posting(id, "공고 " + id, "설명", "FC01", code, "경기 이천", "GMT+9", 3, 120000 + id,
			List.of(new MyJobPostingsResponse.Schedule(10 + id, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 20).atTime(8, 0),
				LocalDate.of(2026, 12, 20).atTime(17, 0), null, null, WorkSchedule.Status.OPEN, 1, 4, 1, 2, 3, true)),
			new BigDecimal("37.1"), new BigDecimal("127.1"), "OPEN_FIELD_HARVEST", "사과", code == null ? null : "수확", 4, 3, true, "41", "41500");
	}
}
