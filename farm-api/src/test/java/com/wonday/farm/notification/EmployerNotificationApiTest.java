package com.wonday.farm.notification;

import static com.wonday.farm.notification.NotificationTestSupport.EMPLOYER_ID;
import static com.wonday.farm.notification.NotificationTestSupport.OTHER_EMPLOYER_ID;
import static com.wonday.farm.notification.NotificationTestSupport.normalized;
import static com.wonday.farm.notification.NotificationTestSupport.principal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.wonday.farm.application.testsupport.ApplicationTestData;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.notification.NotificationTestSupport.FakeJdbc;
import com.wonday.farm.work.validation.WorkApplicantCursor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;

// 고용주 알림 API·서비스 단위 테스트(검증자 작성, 2026-12-04).
// NotificationApi 메서드를 직접 부르고, NotificationService는 가짜 JdbcTemplate·MemberRepository mock으로 실행한다.
// 실제 Security 체인(익명 401·역할 403·CSRF 차단), 실제 SQL 결과·행 잠금·coalesce 동작은 이 테스트에 없다.
@DisplayName("고용주 알림 API·서비스 (가짜 JDBC, 회원 mock)")
class EmployerNotificationApiTest {
	private static final Instant NOW = Instant.parse("2026-12-04T01:02:03.456789123Z");
	private static final LocalDateTime NOW_UTC = LocalDateTime.parse("2026-12-04T01:02:03.456789");
	private final MemberRepository members = mock(MemberRepository.class);
	private FakeJdbc jdbc;
	private NotificationService service;

	@BeforeEach
	void employer() {
		jdbc = new FakeJdbc();
		service = new NotificationService(jdbc, members, Clock.fixed(NOW, ZoneOffset.UTC));
		given(members.findById(EMPLOYER_ID)).willReturn(Optional.of(ApplicationTestData.member(EMPLOYER_ID, MemberRole.EMPLOYER)));
		given(members.findById(OTHER_EMPLOYER_ID)).willReturn(Optional.of(ApplicationTestData.member(OTHER_EMPLOYER_ID, MemberRole.EMPLOYER)));
	}

	private static Map<String, Object> row(long id, LocalDateTime readAt) {
		var row = new LinkedHashMap<String, Object>();
		row.put("id", id); row.put("kind", "APPLICATION_RECEIVED"); row.put("application_id", 9000L + id);
		row.put("job_posting_id", 101L); row.put("work_schedule_id", 201L); row.put("title", "[가상] 사과 수확");
		row.put("worker_name", "가상 근로자"); row.put("work_date", LocalDate.parse("2026-12-10"));
		row.put("occurred_at_utc", LocalDateTime.parse("2026-12-03T00:00:00.123456")); row.put("read_at_utc", readAt);
		return row;
	}

	private static List<Map<String, Object>> rows(long... ids) {
		var out = new ArrayList<Map<String, Object>>();
		for (long id : ids) out.add(row(id, null));
		return out;
	}

	private static void assertError(Throwable thrown, HttpStatus status, String code) {
		assertThat(thrown).isInstanceOf(NotificationException.class);
		var e = (NotificationException) thrown;
		assertThat(e.status).isEqualTo(status);
		assertThat(e.code).isEqualTo(code);
	}

	private static void assertRecipientScoped(FakeJdbc jdbc, long member) {
		assertThat(jdbc.calls).isNotEmpty();
		for (var call : jdbc.calls) {
			assertThat(normalized(call.sql())).contains("recipient_id=? and recipient_role=?");
			assertThat(call.args()).contains(member, "EMPLOYER");
		}
	}

	@Nested
	@DisplayName("API 입구: 로그인·요청 형식")
	class Controller {
		private final NotificationService mocked = mock(NotificationService.class);
		private final NotificationApi api = new NotificationApi(mocked);

		@Test
		@DisplayName("로그아웃(principal 없음)은 목록·건수·읽음 모두 401이고 서비스를 부르지 않음")
		void loggedOut() {
			assertError(catchThrow(() -> api.list(null, new LinkedMultiValueMap<>())), HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED");
			assertError(catchThrow(() -> api.summary(null)), HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED");
			assertError(catchThrow(() -> api.read(null, "1")), HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED");
			verifyNoInteractions(mocked);
		}

		@Test
		@DisplayName("모르는 조회 키·중복 status는 400이고 서비스를 부르지 않음")
		void unknownQuery() {
			var p = principal(EMPLOYER_ID, MemberRole.EMPLOYER);
			var unknown = new LinkedMultiValueMap<String, String>(); unknown.add("recipientId", "2003");
			var duplicated = new LinkedMultiValueMap<String, String>(); duplicated.add("status", "ALL"); duplicated.add("status", "UNREAD");
			assertError(catchThrow(() -> api.list(p, unknown)), HttpStatus.BAD_REQUEST, "INVALID_NOTIFICATION_REQUEST");
			assertError(catchThrow(() -> api.list(p, duplicated)), HttpStatus.BAD_REQUEST, "INVALID_NOTIFICATION_REQUEST");
			verifyNoInteractions(mocked);
		}

		@ParameterizedTest(name = "위조·잘못된 알림 ID \"{0}\" → 400, 서비스 호출 없음")
		@ValueSource(strings = {"0", "-1", "01", "abc", "1.0", " 1", "9223372036854775808", "12345678901234567890"})
		void forgedIdFormat(String id) {
			assertError(catchThrow(() -> api.read(principal(EMPLOYER_ID, MemberRole.EMPLOYER), id)), HttpStatus.BAD_REQUEST, "INVALID_NOTIFICATION_REQUEST");
			verifyNoInteractions(mocked);
		}

		@Test
		@DisplayName("세션의 회원 ID·EMPLOYER 역할만 서비스에 넘기고, 성공·오류 응답 모두 no-store")
		void passesSessionOwnerAndNoStore() {
			var page = new NotificationService.Page(List.of(), null, false);
			given(mocked.list(EMPLOYER_ID, MemberRole.EMPLOYER, "UNREAD", "5", null)).willReturn(page);
			var query = new LinkedMultiValueMap<String, String>(); query.add("status", "UNREAD"); query.add("limit", "5");
			ResponseEntity<NotificationService.Page> ok = api.list(principal(EMPLOYER_ID, MemberRole.EMPLOYER), query);
			assertThat(ok.getBody()).isSameAs(page);
			assertThat(ok.getHeaders().getCacheControl()).isEqualTo("no-store");
			verify(mocked).list(EMPLOYER_ID, MemberRole.EMPLOYER, "UNREAD", "5", null);
			var error = api.error(NotificationException.invalid());
			assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
			assertThat(error.getHeaders().getCacheControl()).isEqualTo("no-store");
			assertThat(error.getBody()).isEqualTo(Map.of("code", "INVALID_NOTIFICATION_REQUEST", "message", "알림 조회 조건을 확인해 주세요."));
		}
	}

	@Nested
	@DisplayName("수신자 본인·현재 DB 역할 검사")
	class Owner {
		@Test
		@DisplayName("DB 역할이 근로자로 바뀐 회원·없는 회원·역할 코드 손상·ID 0은 403이고 SQL 없음")
		void roleChangedOrMissing() {
			given(members.findById(7L)).willReturn(Optional.of(ApplicationTestData.member(7L, MemberRole.WORKER)));
			given(members.findById(8L)).willReturn(Optional.empty());
			given(members.findById(9L)).willReturn(Optional.of(ApplicationTestData.memberWithRoleCode(9L, "ADMIN")));
			for (long id : new long[] {7L, 8L, 9L, 0L}) {
				assertError(catchThrow(() -> service.list(id, MemberRole.EMPLOYER, null, null, null)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
				assertError(catchThrow(() -> service.summary(id, MemberRole.EMPLOYER)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
				assertError(catchThrow(() -> service.read(id, MemberRole.EMPLOYER, 1L)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
			}
			assertError(catchThrow(() -> service.list(EMPLOYER_ID, null, null, null, null)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
			assertThat(jdbc.calls).isEmpty();
		}

		@Test
		@DisplayName("고용주 회원이 WORKER 역할로 요청하면 403(세션 역할과 DB 역할 불일치)")
		void employerAsWorker() {
			assertError(catchThrow(() -> service.list(EMPLOYER_ID, MemberRole.WORKER, null, null, null)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
			assertThat(jdbc.calls).isEmpty();
		}
	}

	@Nested
	@DisplayName("목록·건수: 최신순, ALL/UNREAD, 서버 커서")
	class Listing {
		@Test
		@DisplayName("기본 ALL·20건: 본인 ID·EMPLOYER 조건, ID 내림차순, limit+1 조회")
		void defaultQuery() {
			var page = service.list(EMPLOYER_ID, MemberRole.EMPLOYER, null, null, null);
			assertThat(page.items()).isEmpty();
			assertThat(page.hasMore()).isFalse();
			assertThat(page.nextCursor()).isNull();
			var call = jdbc.calls.getFirst();
			assertThat(normalized(call.sql())).contains("order by id desc limit ?").contains("case ? when 'read' then read_at_utc is not null");
			assertThat(call.args()).containsExactly(EMPLOYER_ID, "EMPLOYER", "ALL", null, null, 21);
			assertRecipientScoped(jdbc, EMPLOYER_ID);
		}

		@Test
		@DisplayName("다음 페이지가 있으면 마지막 항목 ID로 묶인 커서, 그 커서로 다음 조회, 마지막 페이지는 커서 없음")
		void cursorPaging() {
			jdbc.rows = call -> call.args().get(3) == null ? rows(30, 29, 28) : rows(28);
			var first = service.list(EMPLOYER_ID, MemberRole.EMPLOYER, "ALL", "2", null);
			assertThat(first.items()).extracting(NotificationService.Item::notificationId).containsExactly(30L, 29L);
			assertThat(first.hasMore()).isTrue();
			assertThat(WorkApplicantCursor.decode(first.nextCursor(), EMPLOYER_ID, 0, 0, "EMPLOYER:ALL")).isEqualTo(29L);
			var last = service.list(EMPLOYER_ID, MemberRole.EMPLOYER, "ALL", "2", first.nextCursor());
			assertThat(jdbc.calls.get(1).args()).containsExactly(EMPLOYER_ID, "EMPLOYER", "ALL", 29L, 29L, 3);
			assertThat(last.items()).extracting(NotificationService.Item::notificationId).containsExactly(28L);
			assertThat(last.hasMore()).isFalse();
			assertThat(last.nextCursor()).isNull();
		}

		@Test
		@DisplayName("정확히 limit건이면 마지막 페이지(hasMore=false)")
		void exactLimitIsLastPage() {
			jdbc.rows = call -> rows(5, 4);
			var page = service.list(EMPLOYER_ID, MemberRole.EMPLOYER, "UNREAD", "2", null);
			assertThat(page.hasMore()).isFalse();
			assertThat(page.nextCursor()).isNull();
			assertThat(jdbc.calls.getFirst().args().get(2)).isEqualTo("UNREAD");
		}

		@Test
		@DisplayName("다른 고용주·다른 필터·근로자 역할·손상된 커서는 INVALID_CURSOR, SQL 없음")
		void cursorBoundToOwnerAndFilter() {
			String mine = WorkApplicantCursor.encode(EMPLOYER_ID, 0, 0, "EMPLOYER:ALL", 29L);
			String other = WorkApplicantCursor.encode(OTHER_EMPLOYER_ID, 0, 0, "EMPLOYER:ALL", 29L);
			String worker = WorkApplicantCursor.encode(EMPLOYER_ID, 0, 0, "WORKER:ALL", 29L);
			assertError(catchThrow(() -> service.list(EMPLOYER_ID, MemberRole.EMPLOYER, "ALL", null, other)), HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
			assertError(catchThrow(() -> service.list(EMPLOYER_ID, MemberRole.EMPLOYER, "UNREAD", null, mine)), HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
			assertError(catchThrow(() -> service.list(EMPLOYER_ID, MemberRole.EMPLOYER, "ALL", null, worker)), HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
			assertError(catchThrow(() -> service.list(EMPLOYER_ID, MemberRole.EMPLOYER, "ALL", null, "!!")), HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
			assertError(catchThrow(() -> service.list(OTHER_EMPLOYER_ID, MemberRole.EMPLOYER, "ALL", null, mine)), HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
			assertThat(jdbc.calls).isEmpty();
		}

		@ParameterizedTest(name = "잘못된 status·limit \"{0}\" → 400, SQL 없음")
		@ValueSource(strings = {"status=INVALID", "status=all", "limit=0", "limit=101", "limit=-1", "limit=abc", "limit=1000"})
		void invalidFilter(String pair) {
			String[] kv = pair.split("=");
			String status = kv[0].equals("status") ? kv[1] : null, limit = kv[0].equals("limit") ? kv[1] : null;
			assertError(catchThrow(() -> service.list(EMPLOYER_ID, MemberRole.EMPLOYER, status, limit, null)), HttpStatus.BAD_REQUEST, "INVALID_NOTIFICATION_REQUEST");
			assertThat(jdbc.calls).isEmpty();
		}

		@Test
		@DisplayName("행 → 항목: 공고·날짜·지원 ID와 UTC 시각, 이름만 전달(연락처·이력서·사유 필드 없음)")
		void mapsMinimalSnapshot() {
			jdbc.rows = call -> List.of(row(3, LocalDateTime.parse("2026-12-03T05:00:00")));
			var item = service.list(EMPLOYER_ID, MemberRole.EMPLOYER, null, null, null).items().getFirst();
			assertThat(item).isEqualTo(new NotificationService.Item(3L, "APPLICATION_RECEIVED", 9003L, 101L, 201L, "[가상] 사과 수확", "가상 근로자",
				LocalDate.parse("2026-12-10"), OffsetDateTime.parse("2026-12-03T00:00:00.123456Z"), OffsetDateTime.parse("2026-12-03T05:00:00Z")));
			assertThat(java.util.Arrays.stream(NotificationService.Item.class.getRecordComponents()).map(c -> c.getName()))
				.containsExactly("notificationId", "kind", "applicationId", "jobPostingId", "workScheduleId", "title", "workerName", "workDate", "occurredAt", "readAt");
		}

		@Test
		@DisplayName("읽지 않은 건수: 본인·EMPLOYER·read_at_utc is null 조건, null 결과는 0")
		void summary() {
			jdbc.single = call -> 4L;
			assertThat(service.summary(EMPLOYER_ID, MemberRole.EMPLOYER).unreadCount()).isEqualTo(4L);
			assertThat(normalized(jdbc.calls.getFirst().sql())).contains("read_at_utc is null");
			assertRecipientScoped(jdbc, EMPLOYER_ID);
			jdbc.single = call -> null;
			assertThat(service.summary(EMPLOYER_ID, MemberRole.EMPLOYER).unreadCount()).isZero();
		}
	}

	@Nested
	@DisplayName("읽음 처리")
	class Read {
		@Test
		@DisplayName("coalesce로 최초 시각 유지: 이미 읽은 알림은 저장된 최초 readAt을 그대로 반환")
		void keepsFirstReadAt() {
			var first = LocalDateTime.parse("2026-12-03T09:00:00.000001");
			jdbc.rows = call -> List.of(Map.of("read_at_utc", first));
			var result = service.read(EMPLOYER_ID, MemberRole.EMPLOYER, 7L);
			assertThat(result).isEqualTo(new NotificationService.ReadResult(7L, first.atOffset(ZoneOffset.UTC)));
			var update = jdbc.of("update").getFirst();
			assertThat(normalized(update.sql())).contains("set read_at_utc=coalesce(read_at_utc,?)").contains("where id=? and recipient_id=? and recipient_role=?");
			assertThat(update.args()).containsExactly(NOW_UTC, 7L, EMPLOYER_ID, "EMPLOYER");
			assertRecipientScoped(jdbc, EMPLOYER_ID);
			assertThat(service.read(EMPLOYER_ID, MemberRole.EMPLOYER, 7L)).isEqualTo(result);
		}

		@Test
		@DisplayName("다른 고용주의 알림·없는 ID는 404, 갱신 SQL도 본인 조건으로만 실행")
		void othersNotificationNotFound() {
			jdbc.updates = call -> 0;
			assertError(catchThrow(() -> service.read(OTHER_EMPLOYER_ID, MemberRole.EMPLOYER, 7L)), HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND");
			assertRecipientScoped(jdbc, OTHER_EMPLOYER_ID);
		}

		@Test
		@DisplayName("0 이하 ID는 400, SQL 없음")
		void nonPositive() {
			assertError(catchThrow(() -> service.read(EMPLOYER_ID, MemberRole.EMPLOYER, 0L)), HttpStatus.BAD_REQUEST, "INVALID_NOTIFICATION_REQUEST");
			assertThat(jdbc.calls).isEmpty();
		}

		@Test
		@DisplayName("선언 확인: 서비스는 읽기 전용 REPEATABLE_READ, 읽음만 쓰기 트랜잭션")
		void transactions() throws Exception {
			var type = NotificationService.class.getAnnotation(Transactional.class);
			assertThat(type.readOnly()).isTrue();
			var read = NotificationService.class.getMethod("read", long.class, MemberRole.class, long.class).getAnnotation(Transactional.class);
			assertThat(read).isNotNull();
			assertThat(read.readOnly()).isFalse();
		}
	}

	private static Throwable catchThrow(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		return org.assertj.core.api.Assertions.catchThrowable(call);
	}
}
