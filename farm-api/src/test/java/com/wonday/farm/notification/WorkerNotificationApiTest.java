package com.wonday.farm.notification;

import static com.wonday.farm.notification.NotificationTestSupport.EMPLOYER_ID;
import static com.wonday.farm.notification.NotificationTestSupport.WORKER_ID;
import static com.wonday.farm.notification.NotificationTestSupport.normalized;
import static com.wonday.farm.notification.NotificationTestSupport.principal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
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
import org.springframework.http.HttpStatus;
import org.springframework.util.LinkedMultiValueMap;

// 근로자 알림 API·서비스 단위 테스트(검증자 작성, 2026-12-04).
// NotificationApi를 직접 부르고 NotificationService는 가짜 JdbcTemplate·MemberRepository mock으로 실행한다.
// 실제 Security 체인(익명 401·역할 403·CSRF), 실제 SQL 결과·행 잠금·coalesce 동작은 검증하지 않는다.
@DisplayName("근로자 알림 API·서비스 (가짜 JDBC, 회원 mock)")
class WorkerNotificationApiTest {
	private static final long OTHER_WORKER_ID = 1002L;
	private static final Instant NOW = Instant.parse("2026-12-04T01:02:03.456789123Z");
	private static final LocalDateTime NOW_UTC = LocalDateTime.parse("2026-12-04T01:02:03.456789");
	private final MemberRepository members = mock(MemberRepository.class);
	private FakeJdbc jdbc;
	private NotificationService service;

	@BeforeEach
	void worker() {
		jdbc = new FakeJdbc();
		service = new NotificationService(jdbc, members, Clock.fixed(NOW, ZoneOffset.UTC));
		given(members.findById(WORKER_ID)).willReturn(Optional.of(ApplicationTestData.member(WORKER_ID, MemberRole.WORKER)));
		given(members.findById(OTHER_WORKER_ID)).willReturn(Optional.of(ApplicationTestData.member(OTHER_WORKER_ID, MemberRole.WORKER)));
		given(members.findById(EMPLOYER_ID)).willReturn(Optional.of(ApplicationTestData.member(EMPLOYER_ID, MemberRole.EMPLOYER)));
	}

	private static Map<String, Object> row(long id, String kind, LocalDateTime readAt) {
		var row = new LinkedHashMap<String, Object>();
		row.put("id", id); row.put("kind", kind); row.put("application_id", 500L + id);
		row.put("job_posting_id", 101L); row.put("work_schedule_id", 201L); row.put("title", "[가상] 사과 수확");
		row.put("worker_name", null); row.put("work_date", LocalDate.parse("2026-12-11"));
		row.put("occurred_at_utc", LocalDateTime.parse("2026-12-03T00:00:00.123456")); row.put("read_at_utc", readAt);
		return row;
	}

	private static List<Map<String, Object>> rows(long... ids) {
		var out = new ArrayList<Map<String, Object>>();
		for (long id : ids) out.add(row(id, "SELECTED", null));
		return out;
	}

	private static void assertError(Throwable thrown, HttpStatus status, String code) {
		assertThat(thrown).isInstanceOf(NotificationException.class);
		var e = (NotificationException) thrown;
		assertThat(e.status).isEqualTo(status);
		assertThat(e.code).isEqualTo(code);
	}

	private void assertWorkerScoped(long member) {
		assertThat(jdbc.calls).isNotEmpty();
		for (var call : jdbc.calls) {
			assertThat(normalized(call.sql())).contains("recipient_id=? and recipient_role=?");
			assertThat(call.args()).contains(member, "WORKER").doesNotContain("EMPLOYER");
		}
	}

	@Nested
	@DisplayName("API 입구")
	class Controller {
		private final NotificationService mocked = mock(NotificationService.class);
		private final NotificationApi api = new NotificationApi(mocked);

		@Test
		@DisplayName("근로자 세션의 회원 ID·WORKER 역할만 서비스에 전달, 목록·건수·읽음 no-store")
		void passesWorker() {
			var p = principal(WORKER_ID, MemberRole.WORKER);
			var page = new NotificationService.Page(List.of(), null, false);
			given(mocked.list(WORKER_ID, MemberRole.WORKER, "ALL", null, null)).willReturn(page);
			given(mocked.summary(WORKER_ID, MemberRole.WORKER)).willReturn(new NotificationService.Summary(3));
			given(mocked.read(WORKER_ID, MemberRole.WORKER, 9L)).willReturn(new NotificationService.ReadResult(9L, OffsetDateTime.parse("2026-12-04T00:00:00Z")));
			var q = new LinkedMultiValueMap<String, String>(); q.add("status", "ALL");
			var list = api.list(p, q);
			var summary = api.summary(p);
			var read = api.read(p, "9");
			assertThat(list.getBody()).isSameAs(page);
			assertThat(summary.getBody().unreadCount()).isEqualTo(3);
			assertThat(read.getBody().notificationId()).isEqualTo(9L);
			for (var r : List.of(list, summary, read)) assertThat(r.getHeaders().getCacheControl()).isEqualTo("no-store");
			verify(mocked).list(WORKER_ID, MemberRole.WORKER, "ALL", null, null);
			verify(mocked).summary(WORKER_ID, MemberRole.WORKER);
			verify(mocked).read(WORKER_ID, MemberRole.WORKER, 9L);
		}

		@Test
		@DisplayName("로그아웃은 401, 수신자 ID를 쿼리로 넘기는 위조는 400, 서비스 호출 없음")
		void forged() {
			assertError(catchThrowable(() -> api.list(null, new LinkedMultiValueMap<>())), HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED");
			var q = new LinkedMultiValueMap<String, String>(); q.add("recipientRole", "EMPLOYER");
			assertError(catchThrowable(() -> api.list(principal(WORKER_ID, MemberRole.WORKER), q)), HttpStatus.BAD_REQUEST, "INVALID_NOTIFICATION_REQUEST");
			verifyNoInteractions(mocked);
		}
	}

	@Nested
	@DisplayName("세션 역할·DB 역할")
	class Owner {
		@Test
		@DisplayName("DB 역할이 고용주로 바뀐 회원·고용주 회원의 WORKER 요청은 403, SQL 없음")
		void roleMismatch() {
			given(members.findById(7L)).willReturn(Optional.of(ApplicationTestData.member(7L, MemberRole.EMPLOYER)));
			assertError(catchThrowable(() -> service.list(7L, MemberRole.WORKER, null, null, null)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
			assertError(catchThrowable(() -> service.summary(EMPLOYER_ID, MemberRole.WORKER)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
			assertError(catchThrowable(() -> service.read(EMPLOYER_ID, MemberRole.WORKER, 1L)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
			assertError(catchThrowable(() -> service.list(WORKER_ID, MemberRole.EMPLOYER, null, null, null)), HttpStatus.FORBIDDEN, "NOTIFICATION_SESSION_CHANGED");
			assertThat(jdbc.calls).isEmpty();
		}
	}

	@Nested
	@DisplayName("목록·건수")
	class Listing {
		@Test
		@DisplayName("기본 ALL·20: 본인·WORKER 조건, 최신순, 빈 결과는 빈 목록·커서 없음")
		void defaults() {
			var page = service.list(WORKER_ID, MemberRole.WORKER, null, null, null);
			assertThat(page.items()).isEmpty();
			assertThat(page.nextCursor()).isNull();
			assertThat(normalized(jdbc.calls.getFirst().sql())).contains("order by id desc limit ?");
			assertThat(jdbc.calls.getFirst().args()).containsExactly(WORKER_ID, "WORKER", "ALL", null, null, 21);
			assertWorkerScoped(WORKER_ID);
		}

		@Test
		@DisplayName("UNREAD 커서는 WORKER:UNREAD에 묶이고 다음 조회에 이어짐, 다른 근로자·고용주 역할·다른 필터 커서는 거부")
		void cursor() {
			jdbc.rows = call -> call.args().get(3) == null ? rows(40, 39, 38) : rows(38);
			var first = service.list(WORKER_ID, MemberRole.WORKER, "UNREAD", "2", null);
			assertThat(first.items()).extracting(NotificationService.Item::notificationId).containsExactly(40L, 39L);
			assertThat(WorkApplicantCursor.decode(first.nextCursor(), WORKER_ID, 0, 0, "WORKER:UNREAD")).isEqualTo(39L);
			var next = service.list(WORKER_ID, MemberRole.WORKER, "UNREAD", "2", first.nextCursor());
			assertThat(jdbc.calls.get(1).args()).containsExactly(WORKER_ID, "WORKER", "UNREAD", 39L, 39L, 3);
			assertThat(next.hasMore()).isFalse();
			int before = jdbc.calls.size();
			String employerCursor = WorkApplicantCursor.encode(WORKER_ID, 0, 0, "EMPLOYER:UNREAD", 39L);
			assertError(catchThrowable(() -> service.list(OTHER_WORKER_ID, MemberRole.WORKER, "UNREAD", "2", first.nextCursor())), HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
			assertError(catchThrowable(() -> service.list(WORKER_ID, MemberRole.WORKER, "ALL", "2", first.nextCursor())), HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
			assertError(catchThrowable(() -> service.list(WORKER_ID, MemberRole.WORKER, "UNREAD", "2", employerCursor)), HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
			assertThat(jdbc.calls).hasSize(before);
		}

		@Test
		@DisplayName("근로자 항목: 지원 ID·공고·날짜·종류만, workerName은 null(연락처·이력서·사유 필드 없음)")
		void mapsWorkerItem() {
			jdbc.rows = call -> List.of(row(3, "TERMS_CHANGED", null), row(2, "EARLY_ENDED", LocalDateTime.parse("2026-12-03T05:00:00")));
			var items = service.list(WORKER_ID, MemberRole.WORKER, null, null, null).items();
			assertThat(items.getFirst()).isEqualTo(new NotificationService.Item(3L, "TERMS_CHANGED", 503L, 101L, 201L, "[가상] 사과 수확", null,
				LocalDate.parse("2026-12-11"), OffsetDateTime.parse("2026-12-03T00:00:00.123456Z"), null));
			assertThat(items.get(1).readAt()).isEqualTo(OffsetDateTime.parse("2026-12-03T05:00:00Z"));
		}

		@Test
		@DisplayName("읽지 않은 건수: 본인·WORKER 조건만")
		void summary() {
			jdbc.single = call -> 2L;
			assertThat(service.summary(WORKER_ID, MemberRole.WORKER).unreadCount()).isEqualTo(2L);
			assertWorkerScoped(WORKER_ID);
		}
	}

	@Nested
	@DisplayName("읽음")
	class Read {
		@Test
		@DisplayName("본인 알림: coalesce 갱신 후 최초 readAt 반환, 같은 요청 재시도는 같은 결과")
		void own() {
			var first = LocalDateTime.parse("2026-12-03T09:00:00.000001");
			jdbc.rows = call -> List.of(Map.of("read_at_utc", first));
			var r = service.read(WORKER_ID, MemberRole.WORKER, 7L);
			assertThat(r).isEqualTo(new NotificationService.ReadResult(7L, first.atOffset(ZoneOffset.UTC)));
			assertThat(jdbc.of("update").getFirst().args()).containsExactly(NOW_UTC, 7L, WORKER_ID, "WORKER");
			assertThat(service.read(WORKER_ID, MemberRole.WORKER, 7L)).isEqualTo(r);
			assertWorkerScoped(WORKER_ID);
		}

		@Test
		@DisplayName("다른 근로자 알림·고용주 알림 ID는 본인 조건에서 0건 → 404")
		void others() {
			jdbc.updates = call -> 0;
			assertError(catchThrowable(() -> service.read(OTHER_WORKER_ID, MemberRole.WORKER, 7L)), HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND");
			assertWorkerScoped(OTHER_WORKER_ID);
		}
	}
}
