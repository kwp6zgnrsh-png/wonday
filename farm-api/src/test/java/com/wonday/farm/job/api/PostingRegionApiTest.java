package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.exception.PostingRegionErrorHandler;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// 검색 지역 조회·보완 API 단위 테스트(검증자 작성, 2026-12-03). 저장소는 mock, 공고 엔티티는 실제 객체다.
// 실제 보안 필터·CSRF·트랜잭션·잠금·DB 저장은 검증하지 않는다.
@DisplayName("공고 검색 지역 API (standalone MockMvc)")
class PostingRegionApiTest {
	private static final String URL = "/api/job-postings/7/search-region";
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final MemberRepository members = mock(MemberRepository.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PostingRegionApi(postings, members))
		.setControllerAdvice(new PostingRegionErrorHandler())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
	private JobPosting posting;

	@BeforeEach
	void owner() {
		var principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(3L);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
		role(MemberRole.EMPLOYER);
		posting = new JobPosting(new Member("e", "h", "고용주", MemberRole.EMPLOYER), new CreateJobPostingRequest("제목", "내용", "C", "W",
			"경기도 이천시 예시로 1", new BigDecimal("37.123456"), new BigDecimal("127.123456"), "GMT+9", 2, 120000L, List.of(), "OPEN_FIELD_HARVEST"));
		ReflectionTestUtils.setField(posting, "id", 7L);
		given(postings.findOwnedForUpdate(7L, 3L)).willReturn(Optional.of(posting));
	}

	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private void role(MemberRole role) { given(members.findById(3L)).willReturn(Optional.of(new Member("m", "h", "n", role))); }
	private static String body(Object version, String province, String district) {
		return "{\"expectedVersion\":" + version + ",\"provinceCode\":\"" + province + "\",\"districtCode\":\"" + district + "\",\"confirmed\":true}";
	}
	private MockHttpServletResponse send(String json) throws Exception {
		return mvc.perform(put(URL).contentType(MediaType.APPLICATION_JSON).content(json)).andReturn().getResponse();
	}
	private MockHttpServletResponse read() throws Exception { return mvc.perform(get(URL)).andReturn().getResponse(); }
	private static JsonNode json(MockHttpServletResponse r) throws Exception { return JSON.readTree(r.getContentAsString(StandardCharsets.UTF_8)); }
	private void error(MockHttpServletResponse r, int status, String code) throws Exception {
		assertThat(r.getStatus()).isEqualTo(status);
		assertThat(json(r).get("code").asString()).isEqualTo(code);
	}
	private void unsaved() {
		assertThat(posting.getProvinceCode()).isNull();
		assertThat(posting.getDistrictCode()).isNull();
		assertThat(posting.getSearchRegionVersion()).isZero();
		assertThat(posting.getSearchRegionConfirmedAt()).isNull();
	}

	@Test
	@DisplayName("기존 공고 조회는 지역을 추측하지 않고 null·버전 0·저장 금지 헤더로 응답한다")
	void readsNull() throws Exception {
		var r = read();
		assertThat(r.getStatus()).isEqualTo(200);
		assertThat(r.getHeader("Cache-Control")).contains("no-store");
		var v = json(r);
		for (String field : List.of("provinceCode", "districtCode", "confirmedAt", "source")) assertThat(v.get(field).isNull()).as(field).isTrue();
		assertThat(v.get("version").asInt()).isZero();
		assertThat(v.get("workLocation").asString()).isEqualTo("경기도 이천시 예시로 1");
		unsaved();
	}

	@Test
	@DisplayName("저장하면 지역·전용 버전·확인 시각·출처만 바뀌고 주소·좌표·다른 조건은 그대로다")
	void savesOnlyRegion() throws Exception {
		var r = send(body(0, "41", "41500"));

		assertThat(r.getStatus()).isEqualTo(200);
		assertThat(r.getHeader("Cache-Control")).contains("no-store");
		assertThat(json(r).get("version").asInt()).isEqualTo(1);
		assertThat(json(r).get("source").asString()).isEqualTo("EMPLOYER");
		assertThat(posting.getSearchRegionConfirmedAt()).isNotNull();
		assertThat(posting.getDistrictCode()).isEqualTo("41500");
		assertThat(posting.getWorkLocation()).isEqualTo("경기도 이천시 예시로 1");
		assertThat(posting.getLatitude()).isEqualByComparingTo("37.123456");
		assertThat(posting.getLongitude()).isEqualByComparingTo("127.123456");
		assertThat(posting.getWorkGroupId()).isEqualTo("OPEN_FIELD_HARVEST");
		assertThat(posting.getHeadcount()).isEqualTo(2);
		assertThat(posting.getDailyWage()).isEqualTo(120000L);
	}

	@Test
	@DisplayName("같은 지역 재요청은 오래된 버전이어도 현재 결과를 돌려주고 버전·확인 시각을 올리지 않는다")
	void sameRegionIsIdempotent() throws Exception {
		send(body(0, "41", "41500"));
		var confirmedAt = posting.getSearchRegionConfirmedAt();

		for (int version : new int[] {0, 1}) {
			var r = send(body(version, "41", "41500"));
			assertThat(r.getStatus()).isEqualTo(200);
			assertThat(json(r).get("version").asInt()).isEqualTo(1);
		}
		assertThat(posting.getSearchRegionConfirmedAt()).isEqualTo(confirmedAt);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 2, 2147483647})
	@DisplayName("다른 지역을 다른 버전으로 저장하면 409이고 기존 값은 그대로다")
	void versionConflict(int version) throws Exception {
		send(body(0, "41", "41500"));

		error(send(body(version, "41", "41110")), 409, "SEARCH_REGION_VERSION_CONFLICT");

		assertThat(posting.getDistrictCode()).isEqualTo("41500");
		assertThat(posting.getSearchRegionVersion()).isEqualTo(1);
	}

	@Test
	@DisplayName("최신 버전이면 다른 지역으로 다시 바꿀 수 있고, 최대 버전에서는 409다")
	void nextVersion() throws Exception {
		send(body(0, "41", "41500"));
		assertThat(json(send(body(1, "41", "41110"))).get("version").asInt()).isEqualTo(2);
		ReflectionTestUtils.setField(posting, "searchRegionVersion", Integer.MAX_VALUE);
		error(send(body(Integer.MAX_VALUE, "41", "41500")), 409, "SEARCH_REGION_VERSION_EXHAUSTED");
		assertThat(posting.getDistrictCode()).isEqualTo("41110");
	}

	@ParameterizedTest
	@CsvSource({"11,41500", "41,41", "41,99999", "99,41500", "41,11110"})
	@DisplayName("목록에 없는 코드·잘못된 짝은 400이고 저장하지 않는다")
	void badPairs(String province, String district) throws Exception {
		error(send(body(0, province, district)), 400, "INVALID_SEARCH_REGION");
		unsaved();
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"{\"expectedVersion\":0,\"provinceCode\":\"41\",\"districtCode\":\"41500\"}",
		"{\"expectedVersion\":0,\"provinceCode\":\"41\",\"districtCode\":\"41500\",\"confirmed\":false}",
		"{\"expectedVersion\":0,\"provinceCode\":\"41\",\"districtCode\":\"41500\",\"confirmed\":null}",
		"{\"provinceCode\":\"41\",\"districtCode\":\"41500\",\"confirmed\":true}",
		"{\"expectedVersion\":-1,\"provinceCode\":\"41\",\"districtCode\":\"41500\",\"confirmed\":true}",
		"{\"expectedVersion\":\"0\",\"provinceCode\":\"41\",\"districtCode\":\"41500\",\"confirmed\":true}",
		"{\"expectedVersion\":0.5,\"provinceCode\":\"41\",\"districtCode\":\"41500\",\"confirmed\":true}",
		"{\"expectedVersion\":2147483648,\"provinceCode\":\"41\",\"districtCode\":\"41500\",\"confirmed\":true}",
		"{\"expectedVersion\":0,\"provinceCode\":\"\",\"districtCode\":\"41500\",\"confirmed\":true}",
		"{\"expectedVersion\":0,\"provinceCode\":\"41\",\"confirmed\":true}", "{", ""})
	@DisplayName("확인하지 않았거나 형식이 틀린 본문은 400이고 공고를 조회하지 않는다")
	void badBodies(String json) throws Exception {
		error(send(json), 400, "INVALID_SEARCH_REGION");
		verify(postings, never()).findOwnedForUpdate(anyLong(), anyLong());
		unsaved();
	}

	@Test
	@DisplayName("고용주가 아니면 조회·저장 모두 403이고 공고에 접근하지 않는다")
	void workerDenied() throws Exception {
		role(MemberRole.WORKER);
		error(read(), 403, "EMPLOYER_ROLE_REQUIRED");
		error(send(body(0, "41", "41500")), 403, "EMPLOYER_ROLE_REQUIRED");
		given(members.findById(3L)).willReturn(Optional.empty());
		error(read(), 403, "EMPLOYER_ROLE_REQUIRED");
		verifyNoInteractions(postings);
	}

	@Test
	@DisplayName("남의 공고·없는 공고는 같은 404로 응답한다")
	void notOwned() throws Exception {
		given(postings.findOwnedForUpdate(7L, 3L)).willReturn(Optional.empty());
		error(read(), 404, "JOB_POSTING_NOT_FOUND");
		error(send(body(0, "41", "41500")), 404, "JOB_POSTING_NOT_FOUND");
		unsaved();
	}

	@Test
	@DisplayName("본문의 회원·주소 값으로 다른 회원의 공고나 주소를 바꿀 수 없다")
	void ignoresForeignFields() throws Exception {
		send("{\"employerId\":99,\"workLocation\":\"바뀐 주소\",\"latitude\":1," + body(0, "41", "41500").substring(1));
		verify(postings, never()).findOwnedForUpdate(7L, 99L);
		assertThat(posting.getWorkLocation()).isEqualTo("경기도 이천시 예시로 1");
		assertThat(posting.getLatitude()).isEqualByComparingTo("37.123456");
	}

	@Test
	@DisplayName("응답의 확인 시각은 UTC 표기다")
	void confirmedAtIsUtc() throws Exception {
		ReflectionTestUtils.setField(posting, "searchRegionConfirmedAt", java.time.LocalDateTime.parse("2026-12-03T01:02:03.123456"));
		assertThat(OffsetDateTime.parse(json(read()).get("confirmedAt").asString()).toInstant()).isEqualTo(java.time.Instant.parse("2026-12-03T01:02:03.123456Z"));
	}
}
