package com.wonday.farm.change.api;

import static com.wonday.farm.change.testsupport.CancelAllWorld.EMPLOYER;
import static com.wonday.farm.change.testsupport.CancelAllWorld.KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.change.exception.WorkCancellationAllErrorHandler;
import com.wonday.farm.change.testsupport.CancelAllWorld;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.testsupport.SelectionFixtures;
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
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc: 실제 WorkCancellationAllApi + 실제 오류 처리기 + 실제 서비스·명단·코덱, 저장소만 mock.
// 실제 Security 필터 체인·세션·CSRF·hasRole·익명 401·Boot /error·Boot JsonMapper 구성은 통과하지 않는다(미검증).
@DisplayName("CHANGE-05 날짜 전체 취소 API (standalone MockMvc)")
class WorkCancellationAllApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String BASE = "/api/job-postings/101/schedules/201/work-cancellations";
	private static final String SECRET = "SQL [insert into work_change] jdbc:mysql://10.0.0.5 password=s3cr3t 01012345678";
	private CancelAllWorld w;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		w = new CancelAllWorld().normal();
		mvc = MockMvcBuilders.standaloneSetup(new WorkCancellationAllApi(w.service))
			.setControllerAdvice(new WorkCancellationAllErrorHandler())
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
		signIn(EMPLOYER);
	}
	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private void signIn(long id) {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(id);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}
	private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception { return mvc.perform(request).andReturn().getResponse(); }
	private String body(String version) {
		return "{\"expectedTargetsVersion\":\"" + version + "\",\"reasonCode\":\"WEATHER\",\"weatherReasonCode\":\"RAIN\",\"reasonDetail\":\"  강수  \"}";
	}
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
		assertThat(text).doesNotContain("s3cr3t", "jdbc:", "insert into", "01012345678", "Exception", "SECRET-INPUT", "550e8400");
		return json.get("message").asString();
	}
	private tools.jackson.databind.JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
	}

	@Test
	@DisplayName("사전 확인 200: JSON 필드·문자열 상태·64자 확인값·현재 회차 items·null 근무, no-store")
	void preview() throws Exception {
		var json = ok(call(get(BASE + "/preview")));
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("jobPostingId", "workScheduleId", "workDate", "recruitmentStatus",
			"targetsVersion", "confirmedCount", "alreadyCancelledCount", "pendingCount", "items");
		assertThat(json.get("workDate").asString()).isEqualTo("2026-12-10");
		assertThat(json.get("recruitmentStatus").asString()).isEqualTo("OPEN");
		assertThat(json.get("targetsVersion").asString()).matches("[0-9a-f]{64}");
		assertThat(json.get("items")).hasSize(5);
		var pending = json.get("items").get(3);
		assertThat(pending.propertyNames()).containsExactlyInAnyOrder("applicationId", "workerId", "applicationRound", "applicationStatus", "assignmentId", "workStatus");
		assertThat(pending.get("assignmentId").isNull()).isTrue();
		assertThat(pending.get("workStatus").asString()).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("최초 취소 200: 집계·items·+09:00 마이크로초 시각·문자열 sourceVersion, 같은 요청 재전송 200 동일 본문")
	void cancelAndReplay() throws Exception {
		var version = w.version();
		var first = send(BASE, KEY, body(version));
		var json = ok(first);
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("jobPostingId", "workScheduleId", "recruitmentStatus",
			"newlyCancelledCount", "alreadyCancelledCount", "notSelectedCount", "items");
		assertThat(json.get("recruitmentStatus").asString()).isEqualTo("CLOSED");
		assertThat(json.get("newlyCancelledCount").asLong()).isEqualTo(2);
		assertThat(json.get("alreadyCancelledCount").asLong()).isEqualTo(1);
		assertThat(json.get("notSelectedCount").asLong()).isEqualTo(1);
		var item = json.get("items").get(0);
		assertThat(item.get("assignmentId").asLong()).isEqualTo(7001);
		assertThat(item.get("sourceVersion").isString()).isTrue();
		assertThat(item.get("effectiveAt").asString()).isEqualTo("2026-12-05T12:04:05.123456+09:00");
		var again = send(BASE, KEY.toUpperCase(), body(version));
		assertThat(ok(again)).isEqualTo(json);
		assertThat(w.savedChanges).hasSize(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "01", "1.5", "abc", "9223372036854775808", "1e3", "+1"})
	@DisplayName("잘못된 경로 ID(공고·일정): GET·POST 400, 저장소 미호출")
	void invalidPathIds(String id) throws Exception {
		error(call(get("/api/job-postings/" + id + "/schedules/201/work-cancellations/preview")), 400, "INVALID_REQUEST");
		error(call(get("/api/job-postings/101/schedules/" + id + "/work-cancellations/preview")), 400, "INVALID_REQUEST");
		error(send("/api/job-postings/" + id + "/schedules/201/work-cancellations", KEY, body("a".repeat(64))), 400, "INVALID_REQUEST");
		error(send("/api/job-postings/101/schedules/" + id + "/work-cancellations", KEY, body("a".repeat(64))), 400, "INVALID_REQUEST");
		verifyNoInteractions(w.targets, w.requestLocks, w.receipts);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "not-a-uuid", "550e8400-e29b-11d4-a716-446655440000", "550e8400-e29b-41d4-c716-446655440000",
		"550e8400e29b41d4a716446655440000", "550e8400-e29b-41d4-a716-446655440000,550e8400-e29b-41d4-a716-446655440001"})
	@DisplayName("Idempotency-Key: 공백·잘못된 UUID·v4 아님·쉼표 연결 400, 잠금 없음")
	void invalidKeys(String key) throws Exception {
		error(send(BASE, key, body(w.version())), 400, "INVALID_REQUEST");
		verifyNoInteractions(w.requestLocks, w.receipts);
	}

	@Test
	@DisplayName("Idempotency-Key 누락·중복 헤더 400")
	void missingOrDuplicateKey() throws Exception {
		error(send(BASE, null, body(w.version())), 400, "INVALID_REQUEST");
		var duplicate = post(BASE).contentType("application/json").content(body(w.version()))
			.header("Idempotency-Key", KEY, "6fa459ea-ee8a-4ca4-894e-db77e160355e");
		error(call(duplicate), 400, "INVALID_REQUEST");
		var sameTwice = post(BASE).contentType("application/json").content(body(w.version())).header("Idempotency-Key", KEY, KEY);
		error(call(sameTwice), 400, "INVALID_REQUEST");
		verifyNoInteractions(w.requestLocks, w.receipts);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "{", "[]", "null", "{\"expectedTargetsVersion\":1,\"reasonCode\":\"OTHER\"}",
		"{\"expectedTargetsVersion\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"reasonCode\":true}",
		"{\"expectedTargetsVersion\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"reasonCode\":[\"OTHER\"]}",
		"{\"expectedTargetsVersion\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"reasonCode\":\"OTHER\",\"reasonDetail\":{}}",
		"{\"reasonCode\":\"OTHER\"}", "{\"expectedTargetsVersion\":\"aaa\",\"reasonCode\":\"OTHER\"}",
		"{\"expectedTargetsVersion\":\"zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz\",\"reasonCode\":\"OTHER\"}",
		"{\"expectedTargetsVersion\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"}",
		"{\"expectedTargetsVersion\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"reasonCode\":\"RAIN\"}",
		"{\"expectedTargetsVersion\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"reasonCode\":\"WEATHER\"}",
		"{\"expectedTargetsVersion\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"reasonCode\":\"OTHER\",\"weatherReasonCode\":\"RAIN\"}"})
	@DisplayName("본문 오류: 깨진 JSON·비문자열·필수 누락·확인값 형식·사유 조합 400, 쓰기 없음")
	void invalidBodies(String json) throws Exception {
		error(send(BASE, KEY, json), 400, "INVALID_REQUEST");
		verify(w.receipts, never()).saveAndFlush(any());
		verifyNoInteractions(w.streams);
	}

	@Test
	@DisplayName("설명 501 코드 포인트 400·입력 원문 미노출, 500 이모지는 200")
	void detailLength() throws Exception {
		var version = w.version();
		error(send(BASE, KEY, "{\"expectedTargetsVersion\":\"" + version + "\",\"reasonCode\":\"OTHER\",\"reasonDetail\":\"SECRET-INPUT"
			+ "가".repeat(490) + "\"}"), 400, "INVALID_REQUEST");
		var json = ok(send(BASE, KEY, "{\"expectedTargetsVersion\":\"" + version + "\",\"reasonCode\":\"OTHER\",\"reasonDetail\":\" "
			+ "🌧".repeat(500) + " \"}"));
		assertThat(json.get("newlyCancelledCount").asLong()).isEqualTo(2);
		assertThat(w.savedChanges.getFirst().getReasonDetail()).isEqualTo("🌧".repeat(500));
	}

	@Test
	@DisplayName("Content-Type 오류·누락은 415 INVALID_REQUEST JSON")
	void mediaType() throws Exception {
		error(call(post(BASE).header("Idempotency-Key", KEY).contentType("text/plain").content(body(w.version()))), 415, "INVALID_REQUEST");
		error(call(post(BASE).header("Idempotency-Key", KEY).content(body(w.version()))), 415, "INVALID_REQUEST");
		verifyNoInteractions(w.requestLocks);
	}

	@Test
	@DisplayName("403: 근로자·세션 없음 EMPLOYER_ROLE_REQUIRED (GET·POST)")
	void forbidden() throws Exception {
		given(w.members.findById(EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.WORKER)));
		error(call(get(BASE + "/preview")), 403, "EMPLOYER_ROLE_REQUIRED");
		error(send(BASE, KEY, body("a".repeat(64))), 403, "EMPLOYER_ROLE_REQUIRED");
		SecurityContextHolder.clearContext();
		error(call(get(BASE + "/preview")), 403, "EMPLOYER_ROLE_REQUIRED");
		error(send(BASE, KEY, body("a".repeat(64))), 403, "EMPLOYER_ROLE_REQUIRED");
		verifyNoInteractions(w.requestLocks);
	}

	@Test
	@DisplayName("404: 타인 공고 JOB_POSTING_NOT_FOUND·다른 공고 일정 WORK_SCHEDULE_NOT_FOUND, 타인 소유 정보 미노출")
	void notFound() throws Exception {
		given(w.members.findById(99L)).willReturn(Optional.of(SelectionFixtures.member(99L, MemberRole.EMPLOYER)));
		signIn(99L);
		error(call(get(BASE + "/preview")), 404, "WORK_SCHEDULE_NOT_FOUND");
		error(send(BASE, KEY, body("a".repeat(64))), 404, "JOB_POSTING_NOT_FOUND");
		signIn(EMPLOYER);
		error(send("/api/job-postings/101/schedules/202/work-cancellations", KEY, body("a".repeat(64))), 404, "WORK_SCHEDULE_NOT_FOUND");
	}

	@Test
	@DisplayName("409: 명단 변경·같은 키 다른 요청·모집 취소·시작·종료·상태 모순·무결성·순번 소진")
	void conflicts() throws Exception {
		error(send(BASE, KEY, body("b".repeat(64))), 409, "WORK_CANCELLATION_TARGETS_CHANGED");
		var version = w.version();
		ok(send(BASE, KEY, body(version)));
		error(send(BASE, KEY, body(w.version())), 409, "IDEMPOTENCY_KEY_CONFLICT");

		var removed = new CancelAllWorld().normal();
		var removedVersion = removed.version();
		ReflectionTestUtils.setField(removed.schedule, "status", com.wonday.farm.job.entity.WorkSchedule.Status.REMOVED);
		mvc = MockMvcBuilders.standaloneSetup(new WorkCancellationAllApi(removed.service)).setControllerAdvice(new WorkCancellationAllErrorHandler())
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
		error(send(BASE, KEY, body(removedVersion)), 409, "RECRUITMENT_CANCELLED");

		var started = new CancelAllWorld().normal();
		started.clock.now = CancelAllWorld.START;
		use(started);
		error(send(BASE, KEY, body(started.version())), 409, "WORK_ALREADY_STARTED");

		var finished = new CancelAllWorld().normal();
		finished.change(9001, 7001, com.wonday.farm.change.entity.WorkChange.Type.EARLY_ENDED, 1, null);
		use(finished);
		error(send(BASE, KEY, body(finished.version())), 409, "WORK_ALREADY_FINISHED");

		var contradictory = new CancelAllWorld().normal();
		contradictory.assignments.removeIf(a -> a.getId() == 7001);
		use(contradictory);
		error(call(get(BASE + "/preview")), 409, "WORK_STATE_CONFLICT");

		var integrity = new CancelAllWorld().normal();
		willThrow(new DataIntegrityViolationException(SECRET)).given(integrity.receipts).saveAndFlush(any());
		use(integrity);
		error(send(BASE, KEY, body(integrity.version())), 409, "WORK_STATE_CONFLICT");

		var exhausted = new CancelAllWorld().normal();
		exhausted.streamByWorker.put(12L, com.wonday.farm.insurance.testsupport.InsuranceFixtures.stream(12, Long.MAX_VALUE));
		use(exhausted);
		error(send(BASE, KEY, body(exhausted.version())), 409, "WORK_CHANGE_SEQUENCE_EXHAUSTED");
	}

	@Test
	@DisplayName("503(DB 장애·일시 오류·트랜잭션·해석 불가 약정)·500(예기치 못한 오류·손상된 성공 기록), 내부 메시지 미노출")
	void unavailableAndUnexpected() throws Exception {
		for (RuntimeException failure : List.of(new DataAccessResourceFailureException(SECRET), new QueryTimeoutException(SECRET),
				new CannotCreateTransactionException(SECRET))) {
			var x = new CancelAllWorld().normal();
			willThrow(failure).given(x.targets).findCurrent(anyLong());
			willThrow(failure).given(x.targets).findCurrentForUpdate(anyLong());
			use(x);
			error(call(get(BASE + "/preview")), 503, "SERVICE_UNAVAILABLE");
			error(send(BASE, KEY, body("a".repeat(64))), 503, "SERVICE_UNAVAILABLE");
		}
		var zone = new CancelAllWorld().normal();
		ReflectionTestUtils.setField(zone.assignments.get(0), "agreedTimeZone", "Mars/Base");
		use(zone);
		error(send(BASE, KEY, body(zone.version())), 503, "SERVICE_UNAVAILABLE");

		var boom = new CancelAllWorld().normal();
		willThrow(new IllegalStateException(SECRET)).given(boom.targets).findCurrent(anyLong());
		use(boom);
		error(call(get(BASE + "/preview")), 500, "INTERNAL_SERVER_ERROR");

		var corrupt = new CancelAllWorld().normal();
		use(corrupt);
		var corruptVersion = corrupt.version();
		ok(send(BASE, KEY, body(corruptVersion)));
		var original = corrupt.storedReceipts.getFirst();
		corrupt.storedReceipts.set(0, new com.wonday.farm.change.entity.WorkCancellationReceipt(EMPLOYER, KEY, 101, 201,
			original.getRequestFingerprint(), "{\"broken\":", CancelAllWorld.NOW_UTC));
		error(send(BASE, KEY, body(corruptVersion)), 500, "INTERNAL_SERVER_ERROR");
	}

	private void use(CancelAllWorld world) {
		w = world;
		mvc = MockMvcBuilders.standaloneSetup(new WorkCancellationAllApi(world.service)).setControllerAdvice(new WorkCancellationAllErrorHandler())
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
	}
}
