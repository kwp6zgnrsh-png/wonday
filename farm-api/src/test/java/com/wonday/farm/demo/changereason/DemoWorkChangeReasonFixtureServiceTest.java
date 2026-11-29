package com.wonday.farm.demo.changereason;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import com.wonday.farm.application.entity.ApplicationRequestLock;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.application.repository.ApplicationRequestLockRepository;
import com.wonday.farm.application.repository.JobApplicationRepository;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkChangeReasonException;
import com.wonday.farm.change.service.WorkChangeRecorder;
import com.wonday.farm.demo.application.DemoJobApplicationRepository;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkSelectionRepository;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 실제 DemoWorkChangeReasonFixtureService, 저장소·기록기는 mock, Clock은 고정 또는 mock.
// 실제 DB의 시연 표식 조회 SQL·근로자 잠금·트랜잭션 롤백·재시작 후 보존은 검증하지 않는다. 가상 데이터만 사용한다.
@DisplayName("farm-demo CHANGE-04 사유 보완 시연 데이터 준비 (서비스, mock)")
class DemoWorkChangeReasonFixtureServiceTest {
	private static final long EMPLOYER = 10L, WORKER = 123L, P = 4301L;
	// UTC로는 11-28이지만 GMT+9로는 2026-11-29 00:30:00.123456789 (자정 직후)
	private static final Instant NOW = Instant.parse("2026-11-28T15:30:00.123456789Z");
	private static final LocalDate TODAY = LocalDate.parse("2026-11-29");
	private static final String MARKER = "[CHANGE-04 시연·고용주 10·근로자 123·2026-11-29]";
	private static final ZoneOffset KST = ZoneOffset.ofHours(9);
	private static final List<String> TYPES = List.of("CANCELLED", "EARLY_ENDED", "NO_CHANGE");
	private static final Map<String, LocalDate> DATES = Map.of("CANCELLED", TODAY.plusDays(1), "EARLY_ENDED", TODAY.minusDays(3),
		"NO_CHANGE", TODAY.plusDays(2));
	private static final String DETAIL = "[CHANGE-04 시연] 최초 기상 사유";

	private final MemberRepository members = mock(MemberRepository.class);
	private final ApplicationRequestLockRepository locks = mock(ApplicationRequestLockRepository.class);
	private final DemoJobApplicationRepository lookup = mock(DemoJobApplicationRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	private final JobApplicationRepository applications = mock(JobApplicationRepository.class);
	private final WorkSelectionRepository assignments = mock(WorkSelectionRepository.class);
	private final WorkChangeRecorder recorder = mock(WorkChangeRecorder.class);
	private final DemoWorkChangeReasonRepository fixtures = mock(DemoWorkChangeReasonRepository.class);
	private Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
	private final List<JobApplication> savedApps = new ArrayList<>();
	private final List<WorkAssignment> savedAssignments = new ArrayList<>();

	private DemoWorkChangeReasonFixtureService service() {
		return new DemoWorkChangeReasonFixtureService(members, locks, lookup, postings, schedules, applications, assignments, recorder,
			fixtures, clock);
	}

	@BeforeEach
	void ready() {
		given(members.findById(EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.EMPLOYER)));
		given(members.findByLoginId("demo-worker")).willReturn(Optional.of(SelectionFixtures.member(WORKER, MemberRole.WORKER)));
		given(locks.lockWorker(WORKER)).willReturn(Optional.of(mock(ApplicationRequestLock.class)));
		given(lookup.findFixturePosting(eq(EMPLOYER), anyString())).willReturn(Optional.empty());
		given(postings.saveAndFlush(any())).willAnswer(invocation -> {
			JobPosting posting = invocation.getArgument(0);
			ReflectionTestUtils.setField(posting, "id", P);
			return posting;
		});
		var scheduleIds = new AtomicLong(300);
		given(schedules.saveAllAndFlush(any())).willAnswer(invocation -> {
			List<WorkSchedule> list = invocation.getArgument(0);
			for (var schedule : list) ReflectionTestUtils.setField(schedule, "id", scheduleIds.incrementAndGet());
			return list;
		});
		var appIds = new AtomicLong(1000);
		given(applications.saveAndFlush(any())).willAnswer(invocation -> {
			JobApplication app = invocation.getArgument(0);
			ReflectionTestUtils.setField(app, "id", appIds.incrementAndGet());
			savedApps.add(app);
			return app;
		});
		var assignmentIds = new AtomicLong(7000);
		given(assignments.saveAndFlush(any())).willAnswer(invocation -> {
			WorkAssignment assignment = invocation.getArgument(0);
			ReflectionTestUtils.setField(assignment, "id", assignmentIds.incrementAndGet());
			savedAssignments.add(assignment);
			return assignment;
		});
	}

	// DB 조회 결과 흉내
	private static DemoWorkChangeReasonRepository.Row row(long assignmentId, long scheduleId, LocalDate date, String changeType) {
		var values = new HashMap<String, Object>();
		values.put("getAssignmentId", assignmentId);
		values.put("getWorkScheduleId", scheduleId);
		values.put("getWorkDate", date);
		values.put("getChangeType", changeType);
		return (DemoWorkChangeReasonRepository.Row) Proxy.newProxyInstance(DemoWorkChangeReasonRepository.Row.class.getClassLoader(),
			new Class<?>[] {DemoWorkChangeReasonRepository.Row.class},
			(p, m, a) -> m.getName().equals("toString") ? "Row" + values : values.get(m.getName()));
	}
	private static List<DemoWorkChangeReasonRepository.Row> freshRows() {
		return new ArrayList<>(List.of(row(7001, 301, DATES.get("CANCELLED"), "CANCELLED"),
			row(7002, 302, DATES.get("EARLY_ENDED"), "EARLY_ENDED"), row(7003, 303, DATES.get("NO_CHANGE"), null)));
	}
	private static void unavailable(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(WorkChangeReasonException.class, e -> {
			assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
			assertThat(e.code()).isEqualTo("SERVICE_UNAVAILABLE");
		});
	}

	@Test
	@DisplayName("고용주 본인만 준비: 회원 없음·근로자·알 수 없는 역할은 잠금·조회 전에 거절")
	void employerOnly() {
		for (var member : List.of(Optional.<com.wonday.farm.member.Member>empty(), Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.WORKER)),
				Optional.of(SelectionFixtures.memberWithRole(EMPLOYER, "ADMIN")))) {
			given(members.findById(EMPLOYER)).willReturn(member);
			assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOf(AccessDeniedException.class);
		}
		verifyNoInteractions(locks, lookup, postings, schedules, applications, assignments, recorder, fixtures);
	}

	@Test
	@DisplayName("demo-worker 없음·역할 불일치는 409 DEMO_ACCOUNT_UNAVAILABLE, 잠금 없음")
	void demoWorkerUnavailable() {
		for (var worker : List.of(Optional.<com.wonday.farm.member.Member>empty(), Optional.of(SelectionFixtures.member(WORKER, MemberRole.EMPLOYER)),
				Optional.of(SelectionFixtures.memberWithRole(WORKER, "ADMIN")))) {
			given(members.findByLoginId("demo-worker")).willReturn(worker);
			assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOfSatisfying(WorkChangeReasonException.class, e -> {
				assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
				assertThat(e.code()).isEqualTo("DEMO_ACCOUNT_UNAVAILABLE");
			});
		}
		verifyNoInteractions(locks, lookup, postings, recorder);
	}

	@Test
	@DisplayName("근로자 요청 잠금 실패는 503, 시계·조회·생성 없음")
	void lockUnavailable() {
		var spyClock = mock(Clock.class);
		clock = spyClock;
		given(locks.lockWorker(WORKER)).willReturn(Optional.empty());
		unavailable(() -> service().prepare(EMPLOYER));
		verifyNoInteractions(spyClock, lookup, postings, schedules, applications, assignments, recorder, fixtures);
	}

	@Test
	@DisplayName("신규 준비: 잠금 → 시계 1회 → 표식 조회 → 공고·일정·지원·약정 생성, 취소·조기 종료만 내부 기록 경로")
	void createsFixture() {
		var spyClock = mock(Clock.class);
		given(spyClock.instant()).willReturn(NOW);
		clock = spyClock;
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(freshRows());
		var result = service().prepare(EMPLOYER);

		assertThat(result.created()).isTrue();
		assertThat(result.jobPostingId()).isEqualTo(P);
		assertThat(result.workerId()).isEqualTo(WORKER);
		var order = inOrder(members, locks, spyClock, lookup, postings, schedules, applications, assignments, recorder, fixtures);
		order.verify(members).findById(EMPLOYER);
		order.verify(members).findByLoginId("demo-worker");
		order.verify(locks).ensureExists(WORKER);
		order.verify(locks).lockWorker(WORKER);
		order.verify(spyClock).instant();
		order.verify(lookup).findFixturePosting(EMPLOYER, MARKER);
		order.verify(postings).saveAndFlush(any());
		order.verify(schedules).saveAllAndFlush(any());
		order.verify(fixtures).findCases(P, EMPLOYER, WORKER, MARKER);
		verify(spyClock, times(1)).instant();

		var posting = ArgumentCaptor.forClass(JobPosting.class);
		verify(postings).saveAndFlush(posting.capture());
		assertThat(posting.getValue().getTitle()).isEqualTo(MARKER);
		assertThat(posting.getValue().getTimeZone()).isEqualTo("GMT+9");
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<WorkSchedule>> list = ArgumentCaptor.forClass(List.class);
		verify(schedules).saveAllAndFlush(list.capture());
		var saved = list.getValue();
		assertThat(saved).hasSize(3);
		for (int i = 0; i < 3; i++) {
			var date = DATES.get(TYPES.get(i));
			var schedule = saved.get(i);
			assertThat(schedule.getWorkDate()).as(TYPES.get(i)).isEqualTo(date);
			assertThat(schedule.getPlannedStartAt()).isEqualTo(date.atTime(9, 0));
			assertThat(schedule.getPlannedEndAt()).isEqualTo(date.atTime(17, 0));
			assertThat(schedule.getJobPosting()).isSameAs(posting.getValue());
		}
		assertThat(savedApps).hasSize(3).allSatisfy(app -> {
			assertThat(app.getWorkerId()).isEqualTo(WORKER);
			assertThat(app.getStatus()).isEqualTo("SELECTED");
		});
		assertThat(savedAssignments).hasSize(3);
		for (int i = 0; i < 3; i++) {
			var start = saved.get(i).getPlannedStartAt().toInstant(KST);
			assertThat(savedAssignments.get(i).getConfirmedAtUtc()).isEqualTo(LocalDateTime.ofInstant(start.minusSeconds(86400), ZoneOffset.UTC));
			assertThat(savedAssignments.get(i).getApplicationId()).isEqualTo(savedApps.get(i).getId());
			assertThat(savedAssignments.get(i).getAgreedStartAt()).isEqualTo(saved.get(i).getPlannedStartAt());
			assertThat(savedAssignments.get(i).getAgreedTimeZone()).isEqualTo("GMT+9");
		}
		verify(recorder).recordValidatedChange(EMPLOYER, 7001L, WorkChange.Type.CANCELLED, null, WorkChange.Reason.WEATHER,
			WorkChange.WeatherReason.RAIN, DETAIL);
		verify(recorder).recordValidatedChange(EMPLOYER, 7002L, WorkChange.Type.EARLY_ENDED,
			OffsetDateTime.parse("2026-11-26T14:00+09:00"), WorkChange.Reason.WEATHER, WorkChange.WeatherReason.RAIN, DETAIL);
		verifyNoMoreInteractions(recorder);

		assertThat(result.cases()).extracting(DemoWorkChangeReasonFixtureService.FixtureCase::scenario).containsExactlyElementsOf(TYPES);
		assertThat(result.cases()).extracting(DemoWorkChangeReasonFixtureService.FixtureCase::workStatus)
			.containsExactly("CANCELLED", "EARLY_ENDED", "CONFIRMED");
		assertThat(result.cases()).extracting(DemoWorkChangeReasonFixtureService.FixtureCase::assignmentId).containsExactly(7001L, 7002L, 7003L);
		assertThat(result.cases()).allSatisfy(item -> assertThat(item.label()).isNotBlank());
	}

	@Test
	@DisplayName("과거 조기 종료 사례: 약정 종료 + 24시간을 지난 날짜(기준일 - 3일)로 생성")
	void pastEarlyEndIsBeyondInitialDeadline() {
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(freshRows());
		service().prepare(EMPLOYER);
		var early = DATES.get("EARLY_ENDED").atTime(17, 0).toInstant(KST).plusSeconds(86400);
		assertThat(early).isBefore(NOW);
		var cancelled = DATES.get("CANCELLED").atTime(9, 0).toInstant(KST);
		assertThat(cancelled).isAfter(NOW);
	}

	@Test
	@DisplayName("재사용 200용: 생성·기록 호출 없음 → 수정된 사유·버전·최초 시각을 초기화할 경로 없음, 조회 범위는 공고·소유자·근로자·표식")
	void reusesExisting() {
		given(lookup.findFixturePosting(EMPLOYER, MARKER)).willReturn(Optional.of(P));
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(freshRows());
		var result = service().prepare(EMPLOYER);
		assertThat(result.created()).isFalse();
		assertThat(result.jobPostingId()).isEqualTo(P);
		assertThat(result.cases()).hasSize(3);
		verify(fixtures).findCases(P, EMPLOYER, WORKER, MARKER);
		verifyNoInteractions(postings, schedules, applications, assignments, recorder);
	}

	@Test
	@DisplayName("자정 직후: 기준 날짜는 요청 시작 1회 읽은 GMT+9 날짜, 이후 시계가 바뀌어도 같은 날짜로 응답")
	void basisDayFixedOnce() {
		var spyClock = mock(Clock.class);
		given(spyClock.instant()).willReturn(NOW, NOW.plusSeconds(86400 * 3));
		clock = spyClock;
		given(lookup.findFixturePosting(EMPLOYER, MARKER)).willReturn(Optional.of(P));
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(freshRows());
		var result = service().prepare(EMPLOYER);
		verify(spyClock, times(1)).instant();
		verify(lookup).findFixturePosting(EMPLOYER, MARKER);
		assertThat(result.cases()).extracting(DemoWorkChangeReasonFixtureService.FixtureCase::scenario).containsExactlyElementsOf(TYPES);
	}

	@Test
	@DisplayName("사례 분류는 근무일 기준(조회 순서 무관), 정렬은 CANCELLED → EARLY_ENDED → NO_CHANGE")
	void classifiesByDate() {
		given(lookup.findFixturePosting(EMPLOYER, MARKER)).willReturn(Optional.of(P));
		var rows = freshRows();
		Collections.reverse(rows);
		Collections.swap(rows, 0, 1);
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(rows);
		var cases = service().prepare(EMPLOYER).cases();
		assertThat(cases).extracting(DemoWorkChangeReasonFixtureService.FixtureCase::scenario).containsExactlyElementsOf(TYPES);
		assertThat(cases).extracting(DemoWorkChangeReasonFixtureService.FixtureCase::workScheduleId).containsExactly(301L, 302L, 303L);
	}

	@Test
	@DisplayName("재사용 시 사용자가 정상 사례에 변경을 만들었다면 그 상태 그대로 표시 (초기화 없음)")
	void reusedStatesKept() {
		given(lookup.findFixturePosting(EMPLOYER, MARKER)).willReturn(Optional.of(P));
		var rows = freshRows();
		rows.set(2, row(7003, 303, DATES.get("NO_CHANGE"), "CANCELLED"));
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(rows);
		var cases = service().prepare(EMPLOYER).cases();
		assertThat(cases.get(2).workStatus()).isEqualTo("CANCELLED");
		verifyNoInteractions(recorder, postings, applications, assignments);
	}

	@Test
	@DisplayName("사례 누락(2건·0건)·매핑 불가 날짜는 503 (준비 성공으로 반환하지 않음)")
	void missingCasesAre503() {
		given(lookup.findFixturePosting(EMPLOYER, MARKER)).willReturn(Optional.of(P));
		var two = freshRows();
		two.remove(1);
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(two);
		unavailable(() -> service().prepare(EMPLOYER));
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(List.of());
		unavailable(() -> service().prepare(EMPLOYER));
		var unknown = freshRows();
		unknown.add(row(7999, 399, TODAY.plusDays(30), null));
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(unknown);
		unavailable(() -> service().prepare(EMPLOYER));
	}

	@Test
	@DisplayName("한 사례가 빠지고 다른 사례가 중복된 3건도 503 (건수만 맞는 누락을 성공으로 반환하지 않음)")
	void duplicatedCaseWithMissingOneIs503() {
		given(lookup.findFixturePosting(EMPLOYER, MARKER)).willReturn(Optional.of(P));
		var rows = new ArrayList<>(List.of(row(7001, 301, DATES.get("CANCELLED"), "CANCELLED"),
			row(7004, 301, DATES.get("CANCELLED"), null), row(7003, 303, DATES.get("NO_CHANGE"), null)));
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(rows);
		unavailable(() -> service().prepare(EMPLOYER));
	}

	@Test
	@DisplayName("기록 경계·저장 실패는 예외 전파")
	void failuresPropagate() {
		given(fixtures.findCases(anyLong(), anyLong(), anyLong(), anyString())).willReturn(freshRows());
		willThrow(new DataAccessResourceFailureException("down")).given(recorder)
			.recordValidatedChange(anyLong(), anyLong(), any(), any(), any(), any(), anyString());
		assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOf(DataAccessResourceFailureException.class);
		willThrow(new DataAccessResourceFailureException("down")).given(assignments).saveAndFlush(any());
		assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOf(DataAccessResourceFailureException.class);
		willThrow(new DataAccessResourceFailureException("down")).given(postings).saveAndFlush(any());
		assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOf(DataAccessResourceFailureException.class);
		willThrow(new DataAccessResourceFailureException("down")).given(lookup).findFixturePosting(anyLong(), anyString());
		assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOf(DataAccessResourceFailureException.class);
	}

	@Test
	@DisplayName("회원 쓰기·비밀번호 변경 경로 없음, 변경 원본·버전 저장소 의존성 없음, farm-demo 한정·READ_COMMITTED 선언")
	void dependenciesAndDeclarations() throws Exception {
		given(fixtures.findCases(P, EMPLOYER, WORKER, MARKER)).willReturn(freshRows());
		service().prepare(EMPLOYER);
		verify(members).findById(EMPLOYER);
		verify(members).findByLoginId("demo-worker");
		verifyNoMoreInteractions(members);
		var ctor = DemoWorkChangeReasonFixtureService.class.getConstructors();
		assertThat(ctor).hasSize(1);
		assertThat(Arrays.stream(ctor[0].getParameterTypes()).map(Class::getSimpleName))
			.doesNotContain("WorkChangeRepository", "WorkChangeVersionRepository", "ChangeStreamRepository", "WorkChangeReasonService",
				"PasswordEncoder");
		for (var type : List.of(DemoWorkChangeReasonFixtureService.class, DemoWorkChangeReasonApi.class,
				DemoWorkChangeReasonErrorHandler.class, DemoWorkChangeReasonRepository.class)) {
			assertThat(type.getAnnotation(Profile.class)).as(type.getSimpleName()).isNotNull();
			assertThat(type.getAnnotation(Profile.class).value()).as(type.getSimpleName()).containsExactly("farm-demo");
		}
		var tx = DemoWorkChangeReasonFixtureService.class.getMethod("prepare", long.class).getAnnotation(Transactional.class);
		assertThat(tx.isolation()).isEqualTo(Isolation.READ_COMMITTED);
		assertThat(tx.readOnly()).isFalse();
		var query = DemoWorkChangeReasonRepository.class.getMethod("findCases", long.class, long.class, long.class, String.class)
			.getAnnotation(org.springframework.data.jpa.repository.Query.class).value().replaceAll("\\s+", " ");
		assertThat(query).contains("posting.id = :postingId", "posting.employer_id = :employerId", "app.worker_id = :workerId",
			"posting.title = :marker", "left join work_change");
		assertThat(query.toLowerCase()).doesNotContain("update ", "delete ", "insert ");
	}
}
