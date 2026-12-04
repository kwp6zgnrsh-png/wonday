package com.wonday.farm.notification;

import static com.wonday.farm.application.testsupport.ApplicationTestData.KEY;
import static com.wonday.farm.application.testsupport.ApplicationTestData.POSTING_ID;
import static com.wonday.farm.application.testsupport.ApplicationTestData.WORKER_ID;
import static com.wonday.farm.application.testsupport.ApplicationTestData.existing;
import static com.wonday.farm.application.testsupport.ApplicationTestData.member;
import static com.wonday.farm.application.testsupport.ApplicationTestData.posting;
import static com.wonday.farm.application.testsupport.ApplicationTestData.request;
import static com.wonday.farm.application.testsupport.ApplicationTestData.schedule;
import static com.wonday.farm.notification.NotificationTestSupport.normalized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import com.wonday.farm.application.entity.ApplicationRequestLock;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.application.exception.ApplicationException;
import com.wonday.farm.application.repository.ApplicationReceiptRepository;
import com.wonday.farm.application.repository.ApplicationRequestLockRepository;
import com.wonday.farm.application.repository.JobApplicationRepository;
import com.wonday.farm.application.service.ApplicationReceiptCodec;
import com.wonday.farm.application.service.JobApplicationService;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.notification.NotificationTestSupport.FakeJdbc;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 고용주 신규 접수 알림 생성 연결 단위 테스트(검증자 작성, 2026-12-04).
// JobApplicationService는 Repository mock·NotificationWriter mock으로, NotificationWriter는 가짜 JDBC·EntityManager mock으로 실행한다.
// 호출 순서·예외 전파·@Transactional 선언·SQL 문자열은 "코드가 그렇게 부른다/선언했다"는 것만 보여준다.
// 실제 DB 롤백·UNIQUE 위반·ON DUPLICATE KEY 동작·Flyway 적용은 검증하지 않는다.
@DisplayName("고용주 신규 접수 알림 생성 (mock·정적 확인)")
class EmployerNotificationEventsTest {
	private static final Instant NOW = Instant.parse("2026-12-01T01:02:03.456789123Z");
	private static final LocalDateTime NOW_UTC = LocalDateTime.parse("2026-12-01T01:02:03.456789");

	@Nested
	@DisplayName("JobApplicationService → NotificationWriter.applied 연결")
	class Apply {
		private final MemberRepository members = mock(MemberRepository.class);
		private final JobPostingRepository postings = mock(JobPostingRepository.class);
		private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
		private final JobApplicationRepository applications = mock(JobApplicationRepository.class);
		private final ApplicationRequestLockRepository locks = mock(ApplicationRequestLockRepository.class);
		private final ApplicationReceiptRepository receipts = mock(ApplicationReceiptRepository.class);
		private final NotificationWriter writer = mock(NotificationWriter.class);
		private final AtomicLong ids = new AtomicLong(9000);
		private final Map<Long, WorkSchedule> byId = new HashMap<>();
		private JobPosting posting;

		private JobApplicationService service(Instant now) {
			var s = new JobApplicationService(members, postings, schedules, applications, locks, receipts, new ApplicationReceiptCodec(), Clock.fixed(now, ZoneOffset.UTC));
			s.setNotifications(writer);
			return s;
		}

		@BeforeEach
		void openPosting() {
			given(members.findById(WORKER_ID)).willReturn(Optional.of(member(WORKER_ID, MemberRole.WORKER)));
			given(locks.lockWorker(WORKER_ID)).willReturn(Optional.of(BeanUtils.instantiateClass(ApplicationRequestLock.class)));
			given(receipts.findByWorkerIdAndRequestKey(anyLong(), anyString())).willReturn(Optional.empty());
			posting = posting(POSTING_ID, 3);
			given(postings.findByIdForUpdate(POSTING_ID)).willReturn(Optional.of(posting));
			byId.put(201L, schedule(posting, 201, LocalDate.parse("2026-12-10"), 1));
			byId.put(202L, schedule(posting, 202, LocalDate.parse("2026-12-11"), 3));
			given(schedules.findByIdAndJobPosting_Id(anyLong(), anyLong())).willAnswer(i ->
				(long) i.getArgument(1) == POSTING_ID ? Optional.ofNullable(byId.get((long) i.getArgument(0))) : Optional.empty());
			given(applications.findBlockingAssignment(anyLong(), anyLong())).willReturn(Optional.empty());
			given(applications.findCurrentForUpdate(anyLong(), anyLong())).willReturn(Optional.empty());
			given(applications.findCancelledAssignment(anyLong())).willReturn(Optional.empty());
			given(applications.saveAllAndFlush(anyList())).willAnswer(i -> {
				List<JobApplication> list = i.getArgument(0);
				for (var app : list) if (app.getId() == null) ReflectionTestUtils.setField(app, "id", ids.incrementAndGet());
				return list;
			});
			given(receipts.saveAndFlush(any())).willAnswer(i -> i.getArgument(0));
		}

		@Test
		@DisplayName("이틀 접수는 새 지원 ID마다 1건씩 2건, 지원 행·성공 영수증 저장 뒤에 호출")
		void twoDatesTwoNotifications() {
			var result = service(NOW).apply(WORKER_ID, POSTING_ID, KEY, request(201, 1, 202, 3));
			var created = result.body().applications().stream().map(a -> a.applicationId()).toList();
			assertThat(created).containsExactly(9001L, 9002L);
			var order = inOrder(applications, receipts, writer);
			order.verify(applications).saveAllAndFlush(anyList());
			order.verify(receipts).saveAndFlush(any());
			order.verify(writer).applied(9001L);
			order.verify(writer).applied(9002L);
			org.mockito.Mockito.verifyNoMoreInteractions(writer);
		}

		@Test
		@DisplayName("같은 요청 키·같은 내용 재요청(성공 영수증 반환)은 알림을 추가하지 않음")
		void replayAddsNothing() {
			service(NOW).apply(WORKER_ID, POSTING_ID, KEY, request(201, 1, 202, 3));
			var captor = org.mockito.ArgumentCaptor.forClass(com.wonday.farm.application.entity.ApplicationReceipt.class);
			verify(receipts).saveAndFlush(captor.capture());
			given(receipts.findByWorkerIdAndRequestKey(WORKER_ID, KEY)).willReturn(Optional.of(captor.getValue()));
			org.mockito.Mockito.clearInvocations(writer);
			var again = service(NOW.plusSeconds(60)).apply(WORKER_ID, POSTING_ID, KEY, request(202, 3, 201, 1));
			assertThat(again.replayed()).isTrue();
			verifyNoInteractions(writer);
		}

		@Test
		@DisplayName("미선정 뒤 재지원은 새 회차 ID에만 알림, 회차가 끝난 이전 지원 ID에는 알림 없음")
		void reapplicationNotifiesOnlyNewRound() {
			var past = existing(500, 201, 1, "NOT_SELECTED", NOW_UTC.minusDays(3));
			given(applications.findCurrentForUpdate(WORKER_ID, 201L)).willReturn(Optional.of(past));
			given(applications.maxRound(WORKER_ID, 201L)).willReturn(1);
			service(NOW).apply(WORKER_ID, POSTING_ID, KEY, request(201, 1));
			verify(writer).applied(9001L);
			verify(writer, never()).applied(500L);
		}

		@Test
		@DisplayName("실패 경로(정원 마감·시작 시각 경과·조건 버전 변경·이미 지원)는 알림 생성 없음")
		void failuresCreateNothing() {
			given(schedules.countOccupyingAssignments(201L)).willReturn(3L);
			assertConflict(() -> service(NOW).apply(WORKER_ID, POSTING_ID, KEY, request(201, 1)), "CAPACITY_FULL");
			given(schedules.countOccupyingAssignments(201L)).willReturn(0L);
			assertConflict(() -> service(Instant.parse("2026-12-10T00:00:00Z")).apply(WORKER_ID, POSTING_ID, KEY, request(201, 1)), "SCHEDULE_STARTED");
			assertConflict(() -> service(NOW).apply(WORKER_ID, POSTING_ID, KEY, request(201, 2)), "SCHEDULE_TERMS_CHANGED");
			given(applications.findCurrentForUpdate(WORKER_ID, 202L)).willReturn(Optional.of(existing(501, 202, 1, "PENDING", NOW_UTC)));
			assertConflict(() -> service(NOW).apply(WORKER_ID, POSTING_ID, KEY, request(201, 1, 202, 3)), "ALREADY_APPLIED");
			verifyNoInteractions(writer);
		}

		@Test
		@DisplayName("알림 저장 실패는 삼키지 않고 접수 요청 실패로 전파(같은 트랜잭션 롤백 전제, 실제 롤백은 미검증)")
		void writerFailurePropagates() {
			willThrow(new DataIntegrityViolationException("가상 실패")).given(writer).applied(anyLong());
			assertThatThrownBy(() -> service(NOW).apply(WORKER_ID, POSTING_ID, KEY, request(201, 1)))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("선언 확인: apply는 @Transactional, 알림 주입 setter는 필수(@Autowired required=true)")
		void declarations() throws Exception {
			var apply = JobApplicationService.class.getMethod("apply", long.class, long.class, String.class,
				com.wonday.farm.application.dto.ApplyJobPostingRequest.class);
			assertThat(apply.getAnnotation(Transactional.class)).isNotNull();
			var setter = JobApplicationService.class.getMethod("setNotifications", NotificationWriter.class);
			assertThat(setter.getAnnotation(Autowired.class)).isNotNull();
			assertThat(setter.getAnnotation(Autowired.class).required()).isTrue();
		}

		private void assertConflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
			assertThatThrownBy(call).isInstanceOf(ApplicationException.class).extracting(e -> ((ApplicationException) e).code()).isEqualTo(code);
		}
	}

	@Nested
	@DisplayName("NotificationWriter.applied: 고용주 수신자·사건 키·flush·최소 스냅샷")
	class Writer {
		private final List<String> events = new ArrayList<>();
		private final FakeJdbc jdbc = new FakeJdbc(events);
		private final EntityManager entities = mock(EntityManager.class);
		private NotificationWriter writer;

		@BeforeEach
		void create() {
			doAnswer(i -> { events.add("flush"); return null; }).when(entities).flush();
			writer = new NotificationWriter(jdbc, Clock.fixed(NOW, ZoneOffset.UTC), entities);
		}

		@Test
		@DisplayName("JPA flush 뒤 INSERT 1회: 공고 소유자(p.employer_id)·EMPLOYER·apply:<지원ID>·APPLICATION_RECEIVED")
		void insertsEmployerNotification() {
			writer.applied(9001L);
			assertThat(events).containsExactly("flush", "update");
			var insert = jdbc.of("update").getFirst();
			var sql = normalized(insert.sql());
			assertThat(sql).startsWith("insert into farm_notification(").contains(" select p.employer_id,?,?,?,app.id,p.id,s.id,p.title,worker.name,");
			assertThat(sql).contains("where app.id=?");
			assertThat(insert.args()).containsExactly("EMPLOYER", "apply:9001", "APPLICATION_RECEIVED", NOW_UTC, 9001L);
		}

		@Test
		@DisplayName("동일 사건은 ON DUPLICATE KEY에서 id만 다시 쓰고 read_at_utc 등 기존 값을 덮지 않음")
		void duplicateKeepsExisting() {
			writer.applied(9001L);
			var sql = normalized(jdbc.calls.getFirst().sql());
			assertThat(sql).endsWith("on duplicate key update id=farm_notification.id");
			assertThat(sql.substring(sql.indexOf("on duplicate key"))).doesNotContain("read_at_utc");
		}

		@Test
		@DisplayName("소급 생성 없음: 해당 지원 1건 조건으로만 INSERT하고 일괄 조회·반복 없음")
		void noBackfill() {
			writer.applied(9001L);
			assertThat(jdbc.calls).hasSize(1);
			assertThat(jdbc.of("queryForList")).isEmpty();
		}

		@Test
		@DisplayName("새로 노출하는 값은 이름·제목·근무일·사건·시각뿐: 연락처·이력서·사유 컬럼을 읽지 않음")
		void minimalSnapshot() {
			writer.applied(9001L);
			var sql = normalized(jdbc.calls.getFirst().sql());
			for (String forbidden : List.of("phone", "resume", "summary", "experience", "reason", "login_id", "email", "account", "resident", "address"))
				assertThat(sql).as(forbidden).doesNotContain(forbidden);
		}

		@Test
		@DisplayName("선언 확인: Writer는 MANDATORY(기존 업무 트랜잭션 없으면 실패)")
		void mandatory() {
			assertThat(NotificationWriter.class.getAnnotation(Transactional.class).propagation()).isEqualTo(Propagation.MANDATORY);
		}
	}

	@Nested
	@DisplayName("정적 확인: 마이그레이션 파일과 V23 SQL (실행하지 않음)")
	class Migrations {
		private Path dir() throws URISyntaxException {
			return Path.of(EmployerNotificationEventsTest.class.getClassLoader().getResource("db/migration").toURI());
		}

		@Test
		@DisplayName("V1~V23이 중복·누락 없이 하나씩 존재")
		void contiguous() throws Exception {
			var versions = new ArrayList<Integer>();
			try (var files = Files.list(dir())) {
				files.map(p -> p.getFileName().toString()).forEach(name -> {
					var m = Pattern.compile("^V(\\d+)__.+\\.sql$").matcher(name);
					assertThat(m.matches()).as(name).isTrue();
					versions.add(Integer.parseInt(m.group(1)));
				});
			}
			versions.sort(null);
			assertThat(versions).containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, 23).boxed().toList());
		}

		@Test
		@DisplayName("V23: 사건 UNIQUE(수신자·역할·사건 키), 수신자 목록·미읽음 인덱스, 역할 CHECK, 기존 데이터 INSERT 없음")
		void v23() throws IOException, URISyntaxException {
			try (var files = Files.list(dir())) {
				var file = files.filter(p -> p.getFileName().toString().startsWith("V23__")).findFirst().orElseThrow();
				var sql = normalized(Files.readString(file, StandardCharsets.UTF_8)).replaceAll("\\s*([(),])\\s*", "$1");
				assertThat(sql).contains("constraint uq_farm_notification_event unique(recipient_id,recipient_role,event_key)");
				assertThat(sql).contains("index ix_farm_notification_page(recipient_id,recipient_role,id)");
				assertThat(sql).contains("index ix_farm_notification_unread(recipient_id,recipient_role,read_at_utc,id)");
				assertThat(sql).contains("check(recipient_role in('worker','employer'))");
				assertThat(sql).contains("event_key varchar(160)not null").contains("read_at_utc datetime(6)null");
				assertThat(sql).doesNotContain("insert ").doesNotContain("update ");
			}
		}
	}
}
