package com.wonday.farm.work.api;

import static com.wonday.farm.work.testsupport.RecruitmentCloseWorld.KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.RecruitmentCloseReceipt;
import com.wonday.farm.work.exception.RecruitmentCloseErrorHandler;
import com.wonday.farm.work.testsupport.RecruitmentCloseWorld;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import com.wonday.farm.work.validation.RecruitmentCloseInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc: 실제 RecruitmentCloseApi + 실제 오류 처리기 + 실제 서비스·명단·코덱, 저장소만 mock.
// 실제 Security 필터 체인·세션·CSRF·hasRole·익명 401·Boot /error·Boot JsonMapper 구성은 통과하지 않는다(미검증).
// principal이 없을 때의 403은 컨트롤러 방어 코드의 결과이며 실제 체인의 익명 401과 다르다.
@DisplayName("WORK-05 일반 모집 마감 API (standalone MockMvc)")
class RecruitmentCloseApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String BASE = "/api/job-postings/101/schedules/201/recruitment-close";
	private static final String SECRET = "SQL [insert into recruitment_closure] jdbc:mysql://10.0.0.5 password=s3cr3t 01012345678";
	private RecruitmentCloseWorld w;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		w = new RecruitmentCloseWorld().normal();
		mvc = MockMvcBuilders.standaloneSetup(new RecruitmentCloseApi(w.service))
			.setControllerAdvice(new RecruitmentCloseErrorHandler())
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
		signIn(w.employer);
	}
	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private void signIn(long id) {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(id);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}
	private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception { return mvc.perform(request).andReturn().getResponse(); }
	private static String body(String version) { return "{\"expectedTargetsVersion\":\"" + version + "\"}"; }
	private MockHttpServletResponse send(String path, String key, String json) throws Exception {
		var request = post(path).contentType("application/json").content(json);
		if (key != null) request.header("Idempotency-Key", key);
		return call(request);
	}
	private static String error(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(response.getContentType()).startsWith("application/json");
		var text = response.getContentAsString(StandardCharsets.UTF_8);
		var json = JSON.readTree(text);
		assertThat(json.get("code").asString()).isEqualTo(code);
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("code", "message");
		assertThat(text).doesNotContain("s3cr3t", "jdbc:", "insert into", "01012345678", "Exception", "SECRET-INPUT", "f47ac10b");
		return json.get("message").asString();
	}
	private static JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(response.getContentType()).startsWith("application/json");
		return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
	}

	@Test
	@DisplayName("사전 조회 200: 필드·문자열 날짜/상태·64자 확인값·집계·items(이름·전화번호 없음)·null 근무, no-store")
	void preview() throws Exception {
		var json = ok(call(get(BASE + "/preview")));
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("jobPostingId", "workScheduleId", "workDate", "recruitmentStatus",
			"targetsVersion", "confirmedCount", "pendingCount", "items");
		assertThat(json.get("jobPostingId").asLong()).isEqualTo(101);
		assertThat(json.get("workDate").asString()).isEqualTo("2026-12-10");
		assertThat(json.get("recruitmentStatus").asString()).isEqualTo("OPEN");
		assertThat(json.get("targetsVersion").asString()).matches("[0-9a-f]{64}");
		assertThat(json.get("confirmedCount").asLong()).isEqualTo(2);
		assertThat(json.get("pendingCount").asLong()).isEqualTo(1);
		assertThat(json.get("items")).hasSize(5);
		var pending = json.get("items").get(3);
		assertThat(pending.propertyNames()).containsExactlyInAnyOrder("applicationId", "workerId", "applicationRound", "applicationStatus", "assignmentId", "workStatus");
		assertThat(pending.get("applicationId").asLong()).isEqualTo(8004);
		assertThat(pending.get("assignmentId").isNull()).isTrue();
		assertThat(pending.get("workStatus").asString()).isEqualTo("PENDING");
		var text = call(get(BASE + "/preview")).getContentAsString(StandardCharsets.UTF_8);
		assertThat(text).doesNotContain("name", "phone", "회원 ");
	}

	@Test
	@DisplayName("마감 200: 필드·+09:00 마이크로초 시각·이력 ID·집계, 같은 요청 재전송 200 동일 본문")
	void closeAndReplay() throws Exception {
		var version = w.version();
		var first = send(BASE, KEY, body(version));
		var json = ok(first);
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("jobPostingId", "workScheduleId", "recruitmentStatus",
			"closureId", "closedAt", "confirmedCount", "notSelectedCount");
		assertThat(json.get("recruitmentStatus").asString()).isEqualTo("CLOSED");
		assertThat(json.get("closureId").asLong()).isEqualTo(901);
		assertThat(json.get("closedAt").asString()).isEqualTo("2026-12-05T12:04:05.123456+09:00");
		assertThat(json.get("confirmedCount").asLong()).isEqualTo(2);
		assertThat(json.get("notSelectedCount").asLong()).isEqualTo(1);
		var replay = ok(send(BASE, KEY, body(version)));
		assertThat(replay).isEqualTo(json);
		assertThat(w.storedReceipts).hasSize(1);
		assertThat(w.storedClosures).hasSize(1);
	}

	@Test
	@DisplayName("연결 없는 기존 CLOSED: closureId·closedAt JSON null, 미선정 0")
	void legacyClosedNulls() throws Exception {
		w.status(WorkSchedule.Status.CLOSED);
		var json = ok(send(BASE, KEY, body(w.version())));
		assertThat(json.get("closureId").isNull()).isTrue();
		assertThat(json.get("closedAt").isNull()).isTrue();
		assertThat(json.get("notSelectedCount").asLong()).isZero();
	}

	@Test
	@DisplayName("유효 UUID v4 대문자 키는 소문자로 저장, 대문자 확인값도 정규화")
	void uppercase() throws Exception {
		var version = w.version();
		ok(send(BASE, KEY.toUpperCase(), body(version.toUpperCase())));
		assertThat(w.storedReceipts.get(0).getRequestKey()).isEqualTo(KEY);
		assertThat(w.storedReceipts.get(0).getRequestFingerprint()).isEqualTo(RecruitmentCloseInput.fingerprint(101, 201, version));
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "01", "1.5", "abc", "9223372036854775808", " 1", "1 ", "+1", "1e2"})
	@DisplayName("경로 ID 거절(사전 조회·마감 모두): 0·음수·선행 0·소수·문자·범위 초과·공백·부호·지수 → 400, 저장 없음")
	void invalidPathIds(String id) throws Exception {
		error(call(get("/api/job-postings/{p}/schedules/201/recruitment-close/preview", id)), 400, "INVALID_REQUEST");
		error(call(get("/api/job-postings/101/schedules/{s}/recruitment-close/preview", id)), 400, "INVALID_REQUEST");
		error(call(post("/api/job-postings/{p}/schedules/201/recruitment-close", id).contentType("application/json")
			.header("Idempotency-Key", KEY).content(body("a".repeat(64)))), 400, "INVALID_REQUEST");
		error(call(post("/api/job-postings/101/schedules/{s}/recruitment-close", id).contentType("application/json")
			.header("Idempotency-Key", KEY).content(body("a".repeat(64)))), 400, "INVALID_REQUEST");
		verify(w.closures, never()).saveAndFlush(any());
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "not-a-uuid", "f47ac10b-58cc-1372-a567-0e02b2c3d479", "f47ac10b-58cc-4372-c567-0e02b2c3d479",
		"f47ac10b58cc4372a5670e02b2c3d479", " f47ac10b-58cc-4372-a567-0e02b2c3d479"})
	@DisplayName("Idempotency-Key 공백·잘못된 UUID·v4 아님·variant 오류·하이픈 없음 → 400")
	void invalidKeys(String key) throws Exception {
		error(send(BASE, key, body(w.version())), 400, "INVALID_REQUEST");
		verify(w.receipts, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("Idempotency-Key 누락·중복 헤더(같은 값 포함)·쉼표 결합 → 400")
	void missingOrDuplicateKey() throws Exception {
		var version = w.version();
		error(send(BASE, null, body(version)), 400, "INVALID_REQUEST");
		error(call(post(BASE).contentType("application/json").header("Idempotency-Key", KEY, KEY).content(body(version))), 400, "INVALID_REQUEST");
		error(call(post(BASE).contentType("application/json").header("Idempotency-Key", KEY, "9b2c4f1e-7d3a-4c5b-8e6f-0a1b2c3d4e5f")
			.content(body(version))), 400, "INVALID_REQUEST");
		error(send(BASE, KEY + ", 9b2c4f1e-7d3a-4c5b-8e6f-0a1b2c3d4e5f", body(version)), 400, "INVALID_REQUEST");
		verify(w.closures, never()).saveAndFlush(any());
		verify(w.receipts, never()).saveAndFlush(any());
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"expectedTargetsVersion\":null}", "{\"expectedTargetsVersion\":\"\"}", "{\"expectedTargetsVersion\":\"abc\"}",
		"{\"expectedTargetsVersion\":\"zzzz456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\"}",
		"{\"expectedTargetsVersion\":1234}", "{\"expectedTargetsVersion\":true}", "{\"expectedTargetsVersion\":[\"aaaa\"]}",
		"{\"expectedTargetsVersion\":{\"v\":\"aaaa\"}}", "null", "", "{", "{\"expectedTargetsVersion\":\"SECRET-INPUT\"", "[]"})
	@DisplayName("본문 거절: 확인값 누락·null·길이·16진 외·숫자·불리언·배열·객체, null·빈 본문·깨진 JSON → 400, 입력 원문 비노출")
	void invalidBodies(String json) throws Exception {
		error(send(BASE, KEY, json), 400, "INVALID_REQUEST");
		verify(w.closures, never()).saveAndFlush(any());
		verify(w.receipts, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("지원하지 않는 본문 형식(text/plain·form·형식 없음) → 415 전용 JSON 오류")
	void mediaType() throws Exception {
		var json = body(w.version());
		error(call(post(BASE).contentType("text/plain").header("Idempotency-Key", KEY).content(json)), 415, "INVALID_REQUEST");
		error(call(post(BASE).contentType("application/x-www-form-urlencoded").header("Idempotency-Key", KEY).content("expectedTargetsVersion=x")), 415, "INVALID_REQUEST");
		error(call(post(BASE).header("Idempotency-Key", KEY).content(json)), 415, "INVALID_REQUEST");
		verify(w.closures, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("principal 없음(standalone): 403 EMPLOYER_ROLE_REQUIRED, 서비스 미호출 — 실제 체인의 익명 401과 다름")
	void noPrincipal() throws Exception {
		SecurityContextHolder.clearContext();
		error(call(get(BASE + "/preview")), 403, "EMPLOYER_ROLE_REQUIRED");
		error(send(BASE, KEY, body("a".repeat(64))), 403, "EMPLOYER_ROLE_REQUIRED");
		verify(w.members, never()).findById(anyLong());
	}

	@Test
	@DisplayName("DB 역할이 근로자: 사전 조회·마감 403 EMPLOYER_ROLE_REQUIRED")
	void workerRole() throws Exception {
		var version = w.version();
		willReturn(Optional.of(SelectionFixtures.member(w.employer, MemberRole.WORKER))).given(w.members).findById(w.employer);
		error(call(get(BASE + "/preview")), 403, "EMPLOYER_ROLE_REQUIRED");
		error(send(BASE, KEY, body(version)), 403, "EMPLOYER_ROLE_REQUIRED");
	}

	@Test
	@DisplayName("404: 사전 조회 소유 불일치 WORK_SCHEDULE_NOT_FOUND, 마감 공고 없음 JOB_POSTING_NOT_FOUND·일정 없음 WORK_SCHEDULE_NOT_FOUND")
	void notFound() throws Exception {
		var version = w.version();
		error(call(get("/api/job-postings/102/schedules/201/recruitment-close/preview")), 404, "WORK_SCHEDULE_NOT_FOUND");
		error(send("/api/job-postings/102/schedules/201/recruitment-close", KEY, body(version)), 404, "JOB_POSTING_NOT_FOUND");
		error(send("/api/job-postings/101/schedules/202/recruitment-close", KEY, body(version)), 404, "WORK_SCHEDULE_NOT_FOUND");
	}

	@Test
	@DisplayName("409: 명단 변경 TARGETS_CHANGED·모집 취소 RECRUITMENT_CANCELLED·성공 키 다른 본문 IDEMPOTENCY_KEY_CONFLICT·상태 모순 WORK_STATE_CONFLICT")
	void conflicts() throws Exception {
		var version = w.version();
		w.app(8006, 16, 1, "PENDING", true);
		error(send(BASE, KEY, body(version)), 409, "TARGETS_CHANGED");
		var latest = w.version();
		ok(send(BASE, KEY, body(latest)));
		error(send(BASE, KEY, body(w.version())), 409, "IDEMPOTENCY_KEY_CONFLICT");
		var other = new RecruitmentCloseWorld().normal();
		w = other;
		mvc = MockMvcBuilders.standaloneSetup(new RecruitmentCloseApi(w.service)).setControllerAdvice(new RecruitmentCloseErrorHandler())
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
		var v2 = w.version();
		w.status(WorkSchedule.Status.REMOVED);
		error(send(BASE, KEY, body(v2)), 409, "RECRUITMENT_CANCELLED");
		w.status(WorkSchedule.Status.OPEN);
		ReflectionTestUtils.setField(w.find(8004), "status", "SELECTED");
		error(send(BASE, KEY, body(v2)), 409, "WORK_STATE_CONFLICT");
	}

	@Test
	@DisplayName("DB 무결성 예외 → 409 WORK_STATE_CONFLICT, SQL·접속 정보 비노출")
	void integrity() throws Exception {
		var version = w.version();
		willThrow(new DataIntegrityViolationException(SECRET)).given(w.closures).saveAndFlush(any());
		error(send(BASE, KEY, body(version)), 409, "WORK_STATE_CONFLICT");
	}

	@Test
	@DisplayName("DB 접속 장애·쿼리 시간 초과·트랜잭션 생성 실패 → 503 SERVICE_UNAVAILABLE, 비노출")
	void unavailable() throws Exception {
		var version = w.version();
		willThrow(new DataAccessResourceFailureException(SECRET)).given(w.receipts).saveAndFlush(any());
		error(send(BASE, KEY, body(version)), 503, "SERVICE_UNAVAILABLE");
		willThrow(new QueryTimeoutException(SECRET)).given(w.targets).findCurrentForUpdate(anyLong());
		error(send(BASE, KEY, body(version)), 503, "SERVICE_UNAVAILABLE");
		willThrow(new CannotCreateTransactionException(SECRET)).given(w.members).findById(anyLong());
		error(call(get(BASE + "/preview")), 503, "SERVICE_UNAVAILABLE");
	}

	@Test
	@DisplayName("예상하지 못한 예외·손상된 성공 기록 → 500 INTERNAL_SERVER_ERROR(200 아님), 비노출")
	void unexpected() throws Exception {
		var version = w.version();
		w.storedReceipts.add(new RecruitmentCloseReceipt(w.employer, KEY, 101, 201, 901L,
			RecruitmentCloseInput.fingerprint(101, 201, version), "{\"secret\":\"" + SECRET + "\"", RecruitmentCloseWorld.NOW_UTC));
		error(send(BASE, KEY, body(version)), 500, "INTERNAL_SERVER_ERROR");
		var other = new RecruitmentCloseWorld().normal();
		mvc = MockMvcBuilders.standaloneSetup(new RecruitmentCloseApi(other.service)).setControllerAdvice(new RecruitmentCloseErrorHandler())
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
		willThrow(new IllegalStateException(SECRET)).given(other.targets).findCurrent(anyLong());
		error(call(get(BASE + "/preview")), 500, "INTERNAL_SERVER_ERROR");
	}
}
