package com.wonday.farm.change.api;

import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.assignment;
import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.change;
import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.member;
import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.memberWithRoleCode;
import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.stream;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.entity.WorkChange.Reason;
import com.wonday.farm.change.entity.WorkChange.Type;
import com.wonday.farm.change.entity.WorkChange.WeatherReason;
import com.wonday.farm.change.exception.WorkChangeReasonErrorHandler;
import com.wonday.farm.change.repository.WorkChangeRepository;
import com.wonday.farm.change.service.WorkChangeReasonService;
import com.wonday.farm.insurance.entity.ChangeStream;
import com.wonday.farm.insurance.entity.WorkChangeVersion;
import com.wonday.farm.insurance.repository.ChangeStreamRepository;
import com.wonday.farm.insurance.repository.WorkChangeVersionRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkAssignmentRepository;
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
import org.springframework.transaction.TransactionTimedOutException;
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc: 실제 WorkChangeReasonApi + 실제 오류 처리기 + 실제 WorkChangeReasonService, 저장소만 mock.
// 실제 Security 필터 체인·세션 쿠키·CSRF·hasRole·익명 401·Boot /error·Boot JsonMapper 구성은 통과하지 않는다(미검증).
@DisplayName("CHANGE-04 변경 결과 조회·사유 보완 API (standalone MockMvc)")
class WorkChangeReasonApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final long EMPLOYER = 10L, WORKER = 5L, OTHER = 99L;
	private static final String GET_PATH = "/api/work-assignments/31/change";
	private static final String PUT_PATH = "/api/work-assignments/31/change/reason";
	private static final String WIND = "{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"WEATHER\",\"weatherReasonCode\":\"WIND\","
		+ "\"reasonDetail\":\"  현장 확인 결과 강풍으로 작업 취소  \"}";
	private static final String SECRET = "SQL [update work_change] jdbc:mysql://10.0.0.5 password=s3cr3t 01012345678";

	private final MemberRepository members = mock(MemberRepository.class);
	private final WorkAssignmentRepository assignments = mock(WorkAssignmentRepository.class);
	private final WorkChangeRepository changes = mock(WorkChangeRepository.class);
	private final ChangeStreamRepository streams = mock(ChangeStreamRepository.class);
	private final WorkChangeVersionRepository versions = mock(WorkChangeVersionRepository.class);
	private final Clock clock = Clock.fixed(Instant.parse("2026-12-05T03:04:05.123456789Z"), ZoneOffset.UTC);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkChangeReasonApi(
			new WorkChangeReasonService(members, assignments, changes, streams, versions, clock)))
		.setControllerAdvice(new WorkChangeReasonErrorHandler())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
	private WorkAssignment stored;
	private WorkChange current;
	private ChangeStream stream;

	private static WorkAssignmentRepository.Ownership ownership(long workerId, long employerId) {
		return new WorkAssignmentRepository.Ownership() {
			public long getWorkerId() { return workerId; }
			public long getEmployerId() { return employerId; }
		};
	}

	private void signIn(long id) {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(id);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}

	@BeforeEach
	void setUp() {
		signIn(EMPLOYER);
		given(members.findById(EMPLOYER)).willReturn(Optional.of(member(EMPLOYER, MemberRole.EMPLOYER)));
		given(members.findById(WORKER)).willReturn(Optional.of(member(WORKER, MemberRole.WORKER)));
		given(members.findById(OTHER)).willReturn(Optional.of(member(OTHER, MemberRole.EMPLOYER)));
		given(assignments.findOwnership(31L)).willReturn(Optional.of(ownership(WORKER, EMPLOYER)));
		stored = assignment(31L);
		given(assignments.findById(31L)).willReturn(Optional.of(stored));
		given(assignments.findByIdForUpdate(31L)).willReturn(Optional.of(stored));
		current = change(77L, 31L, Type.CANCELLED, Reason.WEATHER, WeatherReason.RAIN, "강수로 작업 취소",
			LocalDateTime.parse("2026-11-29T22:00:00.123456"), LocalDateTime.parse("2026-11-29T22:00:01"));
		ReflectionTestUtils.setField(current, "updatedAt", LocalDateTime.parse("2026-11-29T22:20:00"));
		ReflectionTestUtils.setField(current, "sourceVersion", 3L);
		given(changes.findByAssignmentId(31L)).willReturn(Optional.of(current));
		given(changes.findForUpdate(31L)).willReturn(Optional.of(current));
		stream = stream(WORKER, 40);
		given(streams.lockWorker(WORKER)).willReturn(Optional.of(stream));
		given(versions.saveAndFlush(any())).willAnswer(invocation -> invocation.getArgument(0));
	}
	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception { return mvc.perform(request).andReturn().getResponse(); }
	private MockHttpServletResponse send(String path, String body) throws Exception {
		return call(put(path).contentType("application/json").content(body));
	}
	private static String error(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(response.getContentType()).startsWith("application/json");
		var text = response.getContentAsString(StandardCharsets.UTF_8);
		var json = JSON.readTree(text);
		assertThat(json.get("code").asString()).isEqualTo(code);
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("code", "message");
		assertThat(text).doesNotContain("s3cr3t", "jdbc:", "update work_change", "01012345678", "Exception", "SECRET-INPUT",
			"<script>", "employer", "worker", "99");
		return json.get("message").asString();
	}
	private static tools.jackson.databind.JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(response.getContentType()).startsWith("application/json");
		return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
	}

	@Test
	@DisplayName("GET 200: 세션 회원 ID 사용, 전체 필드·문자열 버전·+09:00 시각, no-store, 쓰기 없음")
	void getOk() throws Exception {
		var json = ok(call(get(GET_PATH)));
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("assignmentId", "agreedTimeZone", "agreedStartAt", "agreedEndAt",
			"agreedBreakStartAt", "agreedBreakEndAt", "changeId", "changeType", "reasonCode", "weatherReasonCode", "reasonDetail",
			"effectiveAt", "recordedAt", "updatedAt", "sourceVersion");
		assertThat(json.get("assignmentId").asLong()).isEqualTo(31L);
		assertThat(json.get("agreedTimeZone").asString()).isEqualTo("GMT+9");
		assertThat(json.get("agreedStartAt").asString()).isEqualTo("2026-11-30T08:00:00+09:00");
		assertThat(json.get("agreedBreakStartAt").asString()).isEqualTo("2026-11-30T12:00:00+09:00");
		assertThat(json.get("changeId").asLong()).isEqualTo(77L);
		assertThat(json.get("changeType").asString()).isEqualTo("CANCELLED");
		assertThat(json.get("reasonCode").asString()).isEqualTo("WEATHER");
		assertThat(json.get("weatherReasonCode").asString()).isEqualTo("RAIN");
		assertThat(json.get("effectiveAt").asString()).isEqualTo("2026-11-30T07:00:00.123456+09:00");
		assertThat(json.get("recordedAt").asString()).isEqualTo("2026-11-30T07:00:01+09:00");
		assertThat(json.get("updatedAt").asString()).isEqualTo("2026-11-30T07:20:00+09:00");
		assertThat(json.get("sourceVersion").isString()).isTrue();
		assertThat(json.get("sourceVersion").asString()).isEqualTo("3");
		verify(members).findById(EMPLOYER);
		verifyNoInteractions(streams, versions);
	}

	@Test
	@DisplayName("GET: null 설명·휴게 없음은 JSON null, 근로자 본인 200")
	void getNulls() throws Exception {
		ReflectionTestUtils.setField(current, "reasonDetail", null);
		ReflectionTestUtils.setField(stored, "agreedBreakStartAt", null);
		ReflectionTestUtils.setField(stored, "agreedBreakEndAt", null);
		signIn(WORKER);
		var json = ok(call(get(GET_PATH)));
		assertThat(json.get("reasonDetail").isNull()).isTrue();
		assertThat(json.get("agreedBreakStartAt").isNull()).isTrue();
		assertThat(json.get("agreedBreakEndAt").isNull()).isTrue();
	}

	@Test
	@DisplayName("PUT 200 실제 변경: 버전 4·수정 시각 갱신, ID·유형·발생·최초 기록 유지, 설명 정규화")
	void putOk() throws Exception {
		var json = ok(send(PUT_PATH, WIND));
		assertThat(json.get("sourceVersion").asString()).isEqualTo("4");
		assertThat(json.get("weatherReasonCode").asString()).isEqualTo("WIND");
		assertThat(json.get("reasonDetail").asString()).isEqualTo("현장 확인 결과 강풍으로 작업 취소");
		assertThat(json.get("updatedAt").asString()).isEqualTo("2026-12-05T12:04:05.123456+09:00");
		assertThat(json.get("changeId").asLong()).isEqualTo(77L);
		assertThat(json.get("changeType").asString()).isEqualTo("CANCELLED");
		assertThat(json.get("effectiveAt").asString()).isEqualTo("2026-11-30T07:00:00.123456+09:00");
		assertThat(json.get("recordedAt").asString()).isEqualTo("2026-11-30T07:00:01+09:00");
		verify(versions).saveAndFlush(any(WorkChangeVersion.class));
	}

	@Test
	@DisplayName("PUT 200 같은 내용: 버전·수정 시각 유지, 새 버전 저장 없음 / 설명 생략은 null로 실제 변경")
	void putSameAndOmit() throws Exception {
		var same = ok(send(PUT_PATH, "{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"WEATHER\",\"weatherReasonCode\":\"RAIN\","
			+ "\"reasonDetail\":\" 강수로 작업 취소 \"}"));
		assertThat(same.get("sourceVersion").asString()).isEqualTo("3");
		assertThat(same.get("updatedAt").asString()).isEqualTo("2026-11-30T07:20:00+09:00");
		verify(versions, never()).saveAndFlush(any());
		var omitted = ok(send(PUT_PATH, "{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"WEATHER\",\"weatherReasonCode\":\"RAIN\"}"));
		assertThat(omitted.get("reasonDetail").isNull()).isTrue();
		assertThat(omitted.get("sourceVersion").asString()).isEqualTo("4");
	}

	@Test
	@DisplayName("요청에 없는 유형·발생·기록 시각·ID를 보내도 수정되지 않음")
	void extraFieldsDoNotModify() throws Exception {
		var response = send(PUT_PATH, "{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"OTHER\",\"reasonDetail\":\"보완\","
			+ "\"changeType\":\"EARLY_ENDED\",\"effectiveAt\":\"2020-01-01T00:00:00Z\",\"recordedAt\":\"2020-01-01T00:00:00Z\","
			+ "\"changeId\":1,\"assignmentId\":2,\"sourceVersion\":\"100\",\"updatedAt\":\"2020-01-01T00:00:00Z\"}");
		assertThat(response.getStatus()).isIn(200, 400);
		assertThat(current.getChangeType()).isEqualTo(Type.CANCELLED);
		assertThat(current.getEffectiveAt()).isEqualTo(LocalDateTime.parse("2026-11-29T22:00:00.123456"));
		assertThat(current.getRecordedAt()).isEqualTo(LocalDateTime.parse("2026-11-29T22:00:01"));
		assertThat(current.getId()).isEqualTo(77L);
		assertThat(current.getAssignmentId()).isEqualTo(31L);
		if (response.getStatus() == 200) {
			var json = JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
			assertThat(json.get("sourceVersion").asString()).isEqualTo("4");
			assertThat(json.get("changeType").asString()).isEqualTo("CANCELLED");
			assertThat(json.get("updatedAt").asString()).isEqualTo("2026-12-05T12:04:05.123456+09:00");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "01", "-1", "abc", "1.0", "1e3", "9223372036854775808", "+1"})
	@DisplayName("잘못된 경로 ID: GET·PUT 모두 400 INVALID_REQUEST, 저장소 미호출")
	void invalidPathIds(String id) throws Exception {
		error(call(get("/api/work-assignments/" + id + "/change")), 400, "INVALID_REQUEST");
		error(send("/api/work-assignments/" + id + "/change/reason", WIND), 400, "INVALID_REQUEST");
		verifyNoInteractions(assignments, changes, streams, versions);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "{", "[]", "null", "\"3\"",
		"{\"expectedSourceVersion\":3,\"reasonCode\":\"OTHER\"}",
		"{\"expectedSourceVersion\":\"3\",\"reasonCode\":true}",
		"{\"expectedSourceVersion\":\"3\",\"reasonCode\":[\"OTHER\"]}",
		"{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"OTHER\",\"reasonDetail\":{\"x\":1}}",
		"{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"WEATHER\",\"weatherReasonCode\":1}",
		"{\"reasonCode\":\"OTHER\"}",
		"{\"expectedSourceVersion\":\"03\",\"reasonCode\":\"OTHER\"}",
		"{\"expectedSourceVersion\":\"0\",\"reasonCode\":\"OTHER\"}",
		"{\"expectedSourceVersion\":\"3\"}",
		"{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"RAIN\"}",
		"{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"WEATHER\"}",
		"{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"OTHER\",\"weatherReasonCode\":\"RAIN\"}"})
	@DisplayName("잘못된 본문·타입·버전·사유 조합은 400, 원문 미노출, 쓰기 없음")
	void invalidBodies(String body) throws Exception {
		error(send(PUT_PATH, body), 400, "INVALID_REQUEST");
		verify(versions, never()).saveAndFlush(any());
		verifyNoInteractions(streams);
	}

	@Test
	@DisplayName("501 코드 포인트 설명은 400, 입력 원문 미노출")
	void tooLongDetail() throws Exception {
		var detail = "SECRET-INPUT" + "가".repeat(500);
		error(send(PUT_PATH, "{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"OTHER\",\"reasonDetail\":\"" + detail + "\"}"), 400, "INVALID_REQUEST");
		verifyNoInteractions(streams, versions);
	}

	@Test
	@DisplayName("Content-Type 오류·누락은 415 INVALID_REQUEST JSON, no-store")
	void unsupportedMediaType() throws Exception {
		error(call(put(PUT_PATH).contentType("text/plain").content(WIND)), 415, "INVALID_REQUEST");
		error(call(put(PUT_PATH).contentType("application/x-www-form-urlencoded").content("reasonCode=OTHER")), 415, "INVALID_REQUEST");
		error(call(put(PUT_PATH).content(WIND)), 415, "INVALID_REQUEST");
		verifyNoInteractions(members, streams, versions);
	}

	@Test
	@DisplayName("403: 근로자 PUT은 EMPLOYER_ROLE_REQUIRED, 알 수 없는 역할 GET은 FARM_ROLE_REQUIRED, 세션 주체 없음도 403")
	void forbidden() throws Exception {
		signIn(WORKER);
		error(send(PUT_PATH, WIND), 403, "EMPLOYER_ROLE_REQUIRED");
		given(members.findById(WORKER)).willReturn(Optional.of(memberWithRoleCode(WORKER, "ADMIN")));
		error(call(get(GET_PATH)), 403, "FARM_ROLE_REQUIRED");
		SecurityContextHolder.clearContext();
		error(call(get(GET_PATH)), 403, "FARM_ROLE_REQUIRED");
		error(send(PUT_PATH, WIND), 403, "EMPLOYER_ROLE_REQUIRED");
		verifyNoInteractions(streams, versions);
	}

	@Test
	@DisplayName("404: 타인 공고·없는 근무는 같은 응답, 변경 없음은 WORK_CHANGE_NOT_FOUND (새 기록 없음)")
	void notFound() throws Exception {
		signIn(OTHER);
		var other = error(call(get(GET_PATH)), 404, "WORK_ASSIGNMENT_NOT_FOUND");
		error(send(PUT_PATH, WIND), 404, "WORK_ASSIGNMENT_NOT_FOUND");
		signIn(EMPLOYER);
		given(assignments.findOwnership(31L)).willReturn(Optional.empty());
		assertThat(error(call(get(GET_PATH)), 404, "WORK_ASSIGNMENT_NOT_FOUND")).isEqualTo(other);
		given(assignments.findOwnership(31L)).willReturn(Optional.of(ownership(WORKER, EMPLOYER)));
		given(changes.findByAssignmentId(31L)).willReturn(Optional.empty());
		given(changes.findForUpdate(31L)).willReturn(Optional.empty());
		error(call(get(GET_PATH)), 404, "WORK_CHANGE_NOT_FOUND");
		error(send(PUT_PATH, WIND), 404, "WORK_CHANGE_NOT_FOUND");
		verify(versions, never()).saveAndFlush(any());
		verify(changes, never()).save(any());
		verify(changes, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("409: 오래된 버전(같은 본문 포함)·버전 소진·무결성 충돌")
	void conflicts() throws Exception {
		error(send(PUT_PATH, WIND.replace("\"3\"", "\"2\"")), 409, "WORK_CHANGE_VERSION_CONFLICT");
		error(send(PUT_PATH, "{\"expectedSourceVersion\":\"2\",\"reasonCode\":\"WEATHER\",\"weatherReasonCode\":\"RAIN\",\"reasonDetail\":\"강수로 작업 취소\"}"),
			409, "WORK_CHANGE_VERSION_CONFLICT");
		ReflectionTestUtils.setField(stream, "lastSequence", Long.MAX_VALUE);
		error(send(PUT_PATH, WIND), 409, "WORK_CHANGE_VERSION_EXHAUSTED");
		ReflectionTestUtils.setField(stream, "lastSequence", 40L);
		willThrow(new DataIntegrityViolationException(SECRET)).given(versions).saveAndFlush(any());
		error(send(PUT_PATH, WIND), 409, "WORK_STATE_CONFLICT");
	}

	@Test
	@DisplayName("503: DB 장애·일시 오류·트랜잭션 생성/시간 초과·해석 불가 약정, 내부 메시지 미노출")
	void unavailable() throws Exception {
		for (RuntimeException failure : List.of(new DataAccessResourceFailureException(SECRET), new QueryTimeoutException(SECRET),
				new CannotCreateTransactionException(SECRET), new TransactionTimedOutException(SECRET))) {
			willThrow(failure).given(changes).findByAssignmentId(anyLong());
			error(call(get(GET_PATH)), 503, "SERVICE_UNAVAILABLE");
			willThrow(failure).given(changes).findForUpdate(anyLong());
			error(send(PUT_PATH, WIND), 503, "SERVICE_UNAVAILABLE");
		}
		org.mockito.Mockito.reset(changes);
		given(changes.findByAssignmentId(31L)).willReturn(Optional.of(current));
		ReflectionTestUtils.setField(stored, "agreedTimeZone", "Mars/Base");
		error(call(get(GET_PATH)), 503, "SERVICE_UNAVAILABLE");
		given(streams.lockWorker(WORKER)).willReturn(Optional.empty());
		error(send(PUT_PATH, WIND), 503, "SERVICE_UNAVAILABLE");
	}

	@Test
	@DisplayName("500: 예상하지 못한 오류는 고정 메시지, 내부 내용 미노출")
	void unexpected() throws Exception {
		willThrow(new IllegalStateException(SECRET)).given(changes).findByAssignmentId(anyLong());
		error(call(get(GET_PATH)), 500, "INTERNAL_SERVER_ERROR");
		willThrow(new NullPointerException(SECRET)).given(changes).findForUpdate(anyLong());
		error(send(PUT_PATH, WIND), 500, "INTERNAL_SERVER_ERROR");
	}
}
