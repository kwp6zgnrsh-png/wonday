package com.wonday.farm.demo.cancelall;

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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.application.repository.JobApplicationRepository;
import com.wonday.farm.change.entity.WorkCancellationRequestLock;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.change.repository.WorkCancellationRequestLockRepository;
import com.wonday.farm.change.service.WorkChangeRecorder;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.dto.TermsVersionRequest;
import com.wonday.farm.work.dto.WorkSelectionResponse;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkSelectionRepository;
import com.wonday.farm.work.service.WorkSelectionService;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 실제 DemoWorkCancellationAllFixtureService, 저장소·기록기·선정 서비스·암호화기는 mock, Clock은 고정 또는 mock.
// 실제 시연 준비 API 호출·개발 DB 생성·표식 SQL·잠금·롤백은 검증하지 않는다. 모든 값은 가상 데이터다.
@DisplayName("farm-demo CHANGE-05 전체 취소 시연 준비·명단 변경 (서비스, mock)")
class DemoWorkCancellationAllFixtureServiceTest {
	private static final long EMPLOYER = 10L, DEMO_WORKER = 123L, P = 4501L;
	// UTC로는 11-28이지만 GMT+9로는 2026-11-29 00:30 (자정 직후)
	private static final Instant NOW = Instant.parse("2026-11-28T15:30:00.123456789Z");
	private static final LocalDate TODAY = LocalDate.parse("2026-11-29");
	private static final List<String> TYPES = List.of("NORMAL", "TARGET_CHANGED", "EMPTY", "ALL_CANCELLED", "STARTED");
	private static final Map<String, LocalDate> DATES = Map.of("NORMAL", TODAY.plusDays(1), "TARGET_CHANGED", TODAY.plusDays(2),
		"EMPTY", TODAY.plusDays(3), "ALL_CANCELLED", TODAY.plusDays(4), "STARTED", TODAY.minusDays(1));
	private static final String MARKER_REGEX = "\\[CHANGE-05 시연·고용주 10·2026-11-29·[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\\]";

	private final MemberRepository members = mock(MemberRepository.class);
	private final PasswordEncoder encoder = mock(PasswordEncoder.class);
	private final WorkCancellationRequestLockRepository requestLocks = mock(WorkCancellationRequestLockRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	private final JobApplicationRepository applications = mock(JobApplicationRepository.class);
	private final WorkSelectionRepository assignments = mock(WorkSelectionRepository.class);
	private final WorkChangeRecorder recorder = mock(WorkChangeRecorder.class);
	private final WorkSelectionService selection = mock(WorkSelectionService.class);
	private final DemoWorkCancellationAllRepository fixtures = mock(DemoWorkCancellationAllRepository.class);
	private Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
	private final List<JobApplication> savedApps = new ArrayList<>();
	private final List<WorkAssignment> savedAssignments = new ArrayList<>();
	private final List<Member> savedMembers = new ArrayList<>();
	private final List<JobPosting> savedPostings = new ArrayList<>();
	private final List<WorkSchedule> savedSchedules = new ArrayList<>();
	private final AtomicLong memberIds = new AtomicLong(200);

	private DemoWorkCancellationAllFixtureService service() {
		return new DemoWorkCancellationAllFixtureService(members, encoder, requestLocks, postings, schedules, applications, assignments,
			recorder, selection, fixtures, clock);
	}
	private static String login(int index) { return "demo-cancel-all-10-" + index; }

	@BeforeEach
	void ready() {
		given(members.findById(EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.EMPLOYER)));
		given(members.findByLoginId(anyString())).willReturn(Optional.empty());
		given(members.findByLoginId("demo-worker")).willReturn(Optional.of(SelectionFixtures.member(DEMO_WORKER, MemberRole.WORKER)));
		given(encoder.encode(any())).willReturn("{hashed}");
		given(members.saveAndFlush(any())).willAnswer(i -> {
			Member m = i.getArgument(0);
			ReflectionTestUtils.setField(m, "id", memberIds.incrementAndGet());
			savedMembers.add(m);
			return m;
		});
		given(requestLocks.lockEmployer(EMPLOYER)).willReturn(Optional.of(mock(WorkCancellationRequestLock.class)));
		var postingIds = new AtomicLong(P - 1);
		given(postings.saveAndFlush(any())).willAnswer(i -> {
			JobPosting posting = i.getArgument(0);
			ReflectionTestUtils.setField(posting, "id", postingIds.incrementAndGet());
			savedPostings.add(posting);
			return posting;
		});
		var scheduleIds = new AtomicLong(500);
		given(schedules.saveAllAndFlush(any())).willAnswer(i -> {
			List<WorkSchedule> list = i.getArgument(0);
			for (var s : list) ReflectionTestUtils.setField(s, "id", scheduleIds.incrementAndGet());
			savedSchedules.addAll(list);
			return list;
		});
		var appIds = new AtomicLong(1000);
		given(applications.saveAndFlush(any())).willAnswer(i -> {
			JobApplication app = i.getArgument(0);
			ReflectionTestUtils.setField(app, "id", appIds.incrementAndGet());
			savedApps.add(app);
			return app;
		});
		var assignmentIds = new AtomicLong(7000);
		given(assignments.saveAndFlush(any())).willAnswer(i -> {
			WorkAssignment a = i.getArgument(0);
			ReflectionTestUtils.setField(a, "id", assignmentIds.incrementAndGet());
			savedAssignments.add(a);
			return a;
		});
		// 사례 조회: 방금 저장한 일정을 그대로 돌려준다 (실제 SQL 아님)
		given(fixtures.findCases(eq(EMPLOYER), anyLong(), anyString())).willAnswer(i -> savedSchedules.stream()
			.filter(s -> s.getJobPosting().getId().equals(i.<Long>getArgument(1)))
			.map(s -> row(s.getId(), s.getWorkDate(), s.getStatus().name())).toList());
	}

	private static DemoWorkCancellationAllRepository.Row row(long id, LocalDate date, String status) {
		var values = new HashMap<String, Object>(Map.of("getWorkScheduleId", id, "getWorkDate", date, "getRecruitmentStatus", status));
		return (DemoWorkCancellationAllRepository.Row) Proxy.newProxyInstance(DemoWorkCancellationAllRepository.Row.class.getClassLoader(),
			new Class<?>[] {DemoWorkCancellationAllRepository.Row.class}, (p, m, a) -> m.getName().equals("toString") ? "Row" + values : values.get(m.getName()));
	}
	private static void code(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, HttpStatus status, String code) {
		assertThatThrownBy(call).isInstanceOfSatisfying(WorkCancellationAllException.class, e -> {
			assertThat(e.status()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
		});
	}
	private long appsOn(WorkSchedule s) { return savedApps.stream().filter(a -> a.getWorkScheduleId() == s.getId()).count(); }
	private long assignedOn(WorkSchedule s) {
		var ids = savedApps.stream().filter(a -> a.getWorkScheduleId() == s.getId()).map(JobApplication::getId).toList();
		return savedAssignments.stream().filter(a -> ids.contains(a.getApplicationId())).count();
	}

	@Nested
	@DisplayName("시연 세트 준비")
	class Prepare {
		@Test
		@DisplayName("고용주 아님(회원 없음·근로자·알 수 없는 역할)은 잠금·생성 전 403")
		void employerOnly() {
			for (var member : List.of(Optional.<Member>empty(), Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.WORKER)),
					Optional.of(SelectionFixtures.memberWithRole(EMPLOYER, "ADMIN")))) {
				given(members.findById(EMPLOYER)).willReturn(member);
				assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOf(AccessDeniedException.class);
			}
			verifyNoInteractions(requestLocks, postings, schedules, applications, assignments, recorder, fixtures, encoder);
		}

		@Test
		@DisplayName("demo-worker 없음·역할 불일치는 409 DEMO_ACCOUNT_UNAVAILABLE, 공고 생성 없음")
		void demoWorker() {
			for (var worker : List.of(Optional.<Member>empty(), Optional.of(SelectionFixtures.member(DEMO_WORKER, MemberRole.EMPLOYER)),
					Optional.of(SelectionFixtures.memberWithRole(DEMO_WORKER, "ADMIN")))) {
				given(members.findByLoginId("demo-worker")).willReturn(worker);
				code(() -> service().prepare(EMPLOYER), HttpStatus.CONFLICT, "DEMO_ACCOUNT_UNAVAILABLE");
			}
			verifyNoInteractions(postings, encoder);
		}

		@Test
		@DisplayName("추가 시연 계정: 기존 WORKER는 그대로 재사용(비밀번호·정보 덮어쓰기 없음), 역할이 다르면 409, 없으면 무작위 해시로 생성")
		void extraWorkers() {
			var existing2 = SelectionFixtures.member(302, MemberRole.WORKER);
			var hash = ReflectionTestUtils.getField(existing2, "passwordHash");
			given(members.findByLoginId(login(2))).willReturn(Optional.of(existing2));
			service().prepare(EMPLOYER);
			assertThat(savedMembers).hasSize(2);
			assertThat(savedMembers).extracting(m -> ReflectionTestUtils.getField(m, "loginId")).containsExactly(login(3), login(4));
			assertThat(savedMembers).allSatisfy(m -> {
				assertThat(m.memberRole()).contains(MemberRole.WORKER);
				assertThat(ReflectionTestUtils.getField(m, "passwordHash")).isEqualTo("{hashed}");
			});
			verify(encoder, times(2)).encode(any());
			assertThat(ReflectionTestUtils.getField(existing2, "passwordHash")).isEqualTo(hash);
			verify(members, never()).saveAndFlush(existing2);

			given(members.findByLoginId(login(3))).willReturn(Optional.of(SelectionFixtures.member(303, MemberRole.EMPLOYER)));
			code(() -> service().prepare(EMPLOYER), HttpStatus.CONFLICT, "DEMO_ACCOUNT_UNAVAILABLE");
		}

		@Test
		@DisplayName("다섯 사례 생성: 날짜·인원 구성·기존 취소 기록 경로, 응답은 사례별 1회·순서 고정, created=true")
		void createsFiveCases() {
			var result = service().prepare(EMPLOYER);
			assertThat(result.created()).isTrue();
			assertThat(result.jobPostingId()).isEqualTo(P);
			assertThat(result.cases()).extracting(DemoWorkCancellationAllFixtureService.FixtureCase::scenario).containsExactlyElementsOf(TYPES);
			assertThat(result.cases()).allSatisfy(c -> {
				assertThat(c.workDate()).isEqualTo(DATES.get(c.scenario()));
				assertThat(c.label()).isNotBlank();
				assertThat(c.recruitmentStatus()).isEqualTo("OPEN");
			});
			var posting = savedPostings.getFirst();
			assertThat(posting.getTitle()).matches(MARKER_REGEX);
			assertThat(posting.getTimeZone()).isEqualTo("GMT+9");
			assertThat(savedSchedules).hasSize(5);
			var byType = new HashMap<String, WorkSchedule>();
			for (int i = 0; i < 5; i++) {
				var s = savedSchedules.get(i);
				assertThat(s.getWorkDate()).isEqualTo(DATES.get(TYPES.get(i)));
				assertThat(s.getPlannedStartAt()).isEqualTo(s.getWorkDate().atTime(9, 0));
				byType.put(TYPES.get(i), s);
			}
			assertThat(appsOn(byType.get("NORMAL"))).isEqualTo(4);
			assertThat(assignedOn(byType.get("NORMAL"))).isEqualTo(3);
			assertThat(appsOn(byType.get("TARGET_CHANGED"))).isEqualTo(2);
			assertThat(assignedOn(byType.get("TARGET_CHANGED"))).isEqualTo(1);
			assertThat(appsOn(byType.get("EMPTY"))).isZero();
			assertThat(appsOn(byType.get("ALL_CANCELLED"))).isEqualTo(2);
			assertThat(assignedOn(byType.get("ALL_CANCELLED"))).isEqualTo(2);
			assertThat(appsOn(byType.get("STARTED"))).isEqualTo(1);
			assertThat(assignedOn(byType.get("STARTED"))).isEqualTo(1);
			// 대기 지원은 PENDING, 확정 지원은 SELECTED
			assertThat(savedApps.stream().filter(a -> a.getStatus().equals("PENDING")).count()).isEqualTo(2);
			assertThat(savedApps).allSatisfy(a -> assertThat(a.getApplicationRound()).isEqualTo(1));
			// 기존 취소 3건(NORMAL 1·ALL_CANCELLED 2)만 내부 기록 경로
			var ids = ArgumentCaptor.forClass(Long.class);
			verify(recorder, times(3)).recordValidatedChange(eq(EMPLOYER), ids.capture(), eq(WorkChange.Type.CANCELLED), eq(null),
				eq(WorkChange.Reason.OTHER), eq(null), eq("[CHANGE-05 시연] 개인 사정으로 먼저 취소"));
			var cancelledSchedules = ids.getAllValues().stream().map(id -> savedAssignments.stream().filter(a -> a.getId().equals(id)).findFirst()
				.orElseThrow().getAgreedWorkDate()).toList();
			assertThat(cancelledSchedules).containsExactlyInAnyOrder(DATES.get("NORMAL"), DATES.get("ALL_CANCELLED"), DATES.get("ALL_CANCELLED"));
			// STARTED: 약정 시작이 기준 시각 이전, 확정은 시작 전
			var started = savedAssignments.stream().filter(a -> a.getAgreedWorkDate().equals(DATES.get("STARTED"))).findFirst().orElseThrow();
			assertThat(started.getAgreedStartAt().toInstant(ZoneOffset.ofHours(9))).isBefore(NOW);
			assertThat(started.getConfirmedAtUtc().toInstant(ZoneOffset.UTC)).isBefore(started.getAgreedStartAt().toInstant(ZoneOffset.ofHours(9)));
			verify(selection, never()).select(anyLong(), anyLong(), anyLong(), anyLong(), any());
		}

		@Test
		@DisplayName("잠금 순서: 고용주 확인 → 요청 잠금 → Clock 1회 → demo-worker → 공고 → 일정 → 사례 조회")
		void order() {
			var spyClock = mock(Clock.class);
			given(spyClock.instant()).willReturn(NOW, NOW.plusSeconds(86400 * 2));
			clock = spyClock;
			service().prepare(EMPLOYER);
			var order = inOrder(members, requestLocks, spyClock, postings, schedules, fixtures);
			order.verify(members).findById(EMPLOYER);
			order.verify(requestLocks).ensureExists(EMPLOYER);
			order.verify(requestLocks).lockEmployer(EMPLOYER);
			order.verify(spyClock).instant();
			order.verify(members).findByLoginId("demo-worker");
			order.verify(postings).saveAndFlush(any());
			order.verify(schedules).saveAllAndFlush(any());
			order.verify(fixtures).findCases(eq(EMPLOYER), eq(P), anyString());
			verify(spyClock, times(1)).instant();
		}

		@Test
		@DisplayName("자정 직후: 기준 날짜는 1회 읽은 GMT+9 날짜, 표식·일정·응답 분류에 같은 날짜")
		void midnight() {
			var result = service().prepare(EMPLOYER);
			assertThat(savedPostings.getFirst().getTitle()).contains("·2026-11-29·");
			assertThat(result.cases().get(0).workDate()).isEqualTo(LocalDate.parse("2026-11-30"));
			assertThat(result.cases().get(4).workDate()).isEqualTo(LocalDate.parse("2026-11-28"));
		}

		@Test
		@DisplayName("준비할 때마다 새 공고·표식(UUID 다름) 추가, 이전 세트 삭제·초기화 없음")
		void eachPrepareAdds() {
			var first = service().prepare(EMPLOYER);
			var second = service().prepare(EMPLOYER);
			assertThat(second.jobPostingId()).isNotEqualTo(first.jobPostingId());
			assertThat(savedPostings).hasSize(2);
			assertThat(savedPostings.get(0).getTitle()).isNotEqualTo(savedPostings.get(1).getTitle());
			assertThat(savedSchedules).hasSize(10);
			verify(postings, never()).delete(any(JobPosting.class));
			verify(schedules, never()).deleteAll(any());
			verify(applications, never()).delete(any());
		}

		@Test
		@DisplayName("응답 사례가 빠지거나 중복·분류 불가면 503 (정상 준비로 반환하지 않음), 조회 순서가 달라도 정상 구성은 허용")
		void casesValidated() {
			given(fixtures.findCases(eq(EMPLOYER), anyLong(), anyString())).willAnswer(i -> {
				var rows = new ArrayList<>(savedSchedules.stream().map(s -> row(s.getId(), s.getWorkDate(), "OPEN")).toList());
				Collections.reverse(rows);
				return rows;
			});
			assertThat(service().prepare(EMPLOYER).cases()).extracting(DemoWorkCancellationAllFixtureService.FixtureCase::scenario)
				.containsExactlyElementsOf(TYPES);
			List<java.util.function.Function<List<WorkSchedule>, List<DemoWorkCancellationAllRepository.Row>>> broken = List.of(
				list -> List.of(),
				list -> list.subList(0, 4).stream().map(s -> row(s.getId(), s.getWorkDate(), "OPEN")).toList(),
				list -> { var rows = new ArrayList<>(list.subList(0, 4).stream().map(s -> row(s.getId(), s.getWorkDate(), "OPEN")).toList());
					rows.add(row(999, list.get(0).getWorkDate(), "OPEN")); return rows; },
				list -> { var rows = new ArrayList<>(list.stream().map(s -> row(s.getId(), s.getWorkDate(), "OPEN")).toList());
					rows.add(row(999, list.get(0).getWorkDate(), "OPEN")); return rows; },
				list -> { var rows = new ArrayList<>(list.subList(0, 4).stream().map(s -> row(s.getId(), s.getWorkDate(), "OPEN")).toList());
					rows.add(row(999, TODAY.plusDays(30), "OPEN")); return rows; });
			for (var make : broken) {
				savedSchedules.clear();
				given(fixtures.findCases(eq(EMPLOYER), anyLong(), anyString())).willAnswer(i -> make.apply(List.copyOf(savedSchedules)));
				code(() -> service().prepare(EMPLOYER), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			}
		}

		@Test
		@DisplayName("저장·기록 실패는 예외 전파")
		void failures() {
			willThrow(new DataAccessResourceFailureException("down")).given(recorder)
				.recordValidatedChange(anyLong(), anyLong(), any(), any(), any(), any(), anyString());
			assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOf(DataAccessResourceFailureException.class);
			willThrow(new DataAccessResourceFailureException("down")).given(postings).saveAndFlush(any());
			assertThatThrownBy(() -> service().prepare(EMPLOYER)).isInstanceOf(DataAccessResourceFailureException.class);
			given(requestLocks.lockEmployer(EMPLOYER)).willReturn(Optional.empty());
			code(() -> service().prepare(EMPLOYER), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		}
	}

	@Nested
	@DisplayName("명단 변경 보조")
	class Roster {
		private JobPosting posting;
		private WorkSchedule target;
		private Member fourth;

		@BeforeEach
		void fixture() {
			service().prepare(EMPLOYER);
			posting = savedPostings.getFirst();
			given(postings.findOwnedForUpdate(P, EMPLOYER)).willReturn(Optional.of(posting));
			target = savedSchedules.get(1);
			given(schedules.findByIdAndJobPosting_Id(anyLong(), eq(P))).willAnswer(i -> savedSchedules.stream()
				.filter(s -> s.getId().equals(i.<Long>getArgument(0))).findFirst());
			fourth = savedMembers.stream().filter(m -> login(4).equals(ReflectionTestUtils.getField(m, "loginId"))).findFirst().orElseThrow();
			given(members.findByLoginId(login(4))).willReturn(Optional.of(fourth));
			given(applications.findCurrentForUpdate(anyLong(), anyLong())).willReturn(Optional.empty());
			given(applications.maxRound(anyLong(), anyLong())).willReturn(0);
			savedApps.clear();
			org.mockito.Mockito.clearInvocations(requestLocks, postings, schedules, applications, selection, members);
		}
		private DemoWorkCancellationAllFixtureService.MutationResponse change(boolean select) {
			return service().changeRoster(EMPLOYER, P, target.getId(), select);
		}

		@Test
		@DisplayName("대기자 추가: 시연 근로자 4의 새 회차 PENDING 생성(changed), 반복 호출은 중복 생성 없음(changed=false)")
		void addPending() {
			var first = change(false);
			assertThat(first.changed()).isTrue();
			assertThat(first.status()).isEqualTo("PENDING");
			assertThat(first.assignmentId()).isNull();
			assertThat(savedApps).hasSize(1);
			assertThat(savedApps.getFirst().getWorkerId()).isEqualTo(fourth.getId());
			assertThat(savedApps.getFirst().getApplicationRound()).isEqualTo(1);
			assertThat(savedApps.getFirst().getAppliedTermsVersion()).isEqualTo(target.getTermsVersion());
			given(applications.findCurrentForUpdate(fourth.getId(), target.getId())).willReturn(Optional.of(savedApps.getFirst()));
			var again = change(false);
			assertThat(again.changed()).isFalse();
			assertThat(savedApps).hasSize(1);
			verify(selection, never()).select(anyLong(), anyLong(), anyLong(), anyLong(), any());
		}

		@Test
		@DisplayName("과거 회차가 있으면 다음 회차로 생성, 회차 값 이상(음수·MAX)은 503")
		void rounds() {
			given(applications.maxRound(anyLong(), anyLong())).willReturn(2);
			change(false);
			assertThat(savedApps.getFirst().getApplicationRound()).isEqualTo(3);
			given(applications.maxRound(anyLong(), anyLong())).willReturn(-1);
			code(() -> change(false), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			given(applications.maxRound(anyLong(), anyLong())).willReturn(Integer.MAX_VALUE);
			code(() -> change(false), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		}

		@Test
		@DisplayName("새 선정: 기존 WorkSelectionService.select 계약(고용주·공고·일정·지원·현재 조건 버전) 사용, 재요청 결과면 changed=false")
		void select() {
			var body = new WorkSelectionResponse(1001, target.getId(), fourth.getId(), "SELECTED", 7101, target.getTermsVersion(), null, "CONFIRMED", null, null);
			given(selection.select(anyLong(), anyLong(), anyLong(), anyLong(), any())).willReturn(new WorkSelectionService.Result(false, body));
			var result = change(true);
			assertThat(result.changed()).isTrue();
			assertThat(result.assignmentId()).isEqualTo(7101L);
			var request = ArgumentCaptor.forClass(TermsVersionRequest.class);
			verify(selection).select(eq(EMPLOYER), eq(P), eq(target.getId()), eq(savedApps.getFirst().getId()), request.capture());
			assertThat(request.getValue().termsVersion()).isEqualTo(target.getTermsVersion());
			given(applications.findCurrentForUpdate(fourth.getId(), target.getId())).willReturn(Optional.of(savedApps.getFirst()));
			given(selection.select(anyLong(), anyLong(), anyLong(), anyLong(), any())).willReturn(new WorkSelectionService.Result(true, body));
			assertThat(change(true).changed()).isFalse();
			assertThat(savedApps).hasSize(1);
		}

		@Test
		@DisplayName("잠금 순서: 고용주 → 요청 잠금 → 공고 → 일정 → Clock → 시연 근로자 → 지원 잠금")
		void order() {
			var spyClock = mock(Clock.class);
			given(spyClock.instant()).willReturn(NOW);
			clock = spyClock;
			change(false);
			var order = inOrder(members, requestLocks, postings, schedules, spyClock, applications);
			order.verify(members).findById(EMPLOYER);
			order.verify(requestLocks).ensureExists(EMPLOYER);
			order.verify(requestLocks).lockEmployer(EMPLOYER);
			order.verify(postings).findOwnedForUpdate(P, EMPLOYER);
			order.verify(schedules).findByIdAndJobPosting_Id(target.getId(), P);
			order.verify(spyClock).instant();
			order.verify(members).findByLoginId(login(4));
			order.verify(applications).findCurrentForUpdate(fourth.getId(), target.getId());
		}

		@Test
		@DisplayName("TARGET_CHANGED 사례에서만 허용: 다른 사례 일정·다른 공고 일정은 404 DEMO_FIXTURE_NOT_FOUND")
		void onlyTargetChanged() {
			for (int i : new int[] {0, 2, 3, 4}) {
				var other = savedSchedules.get(i);
				code(() -> service().changeRoster(EMPLOYER, P, other.getId(), false), HttpStatus.NOT_FOUND, "DEMO_FIXTURE_NOT_FOUND");
			}
			code(() -> service().changeRoster(EMPLOYER, P, 99999, false), HttpStatus.NOT_FOUND, "DEMO_FIXTURE_NOT_FOUND");
			verify(applications, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("소유자·전용 표식 확인: 타인 공고 404, 표식 없음·다른 고용주 표식·잘못된 날짜 404")
		void markerAndOwner() {
			given(postings.findOwnedForUpdate(P, EMPLOYER)).willReturn(Optional.empty());
			code(() -> change(false), HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND");
			given(postings.findOwnedForUpdate(P, EMPLOYER)).willReturn(Optional.of(posting));
			var title = posting.getTitle();
			for (var bad : List.of("[가상] 일반 공고", title.replace("고용주 10·", "고용주 11·"), title.replace("2026-11-29", "2026-13-40"),
					title + " ", title.replace("CHANGE-05", "CHANGE-04"))) {
				ReflectionTestUtils.setField(posting, "title", bad);
				code(() -> change(false), HttpStatus.NOT_FOUND, "DEMO_FIXTURE_NOT_FOUND");
			}
			verify(applications, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("종료된 사례(OPEN 아님)는 409 DEMO_ROSTER_NOT_EDITABLE, 시작 이후는 409 WORK_ALREADY_STARTED")
		void closedOrStarted() {
			for (var status : List.of(WorkSchedule.Status.CLOSED, WorkSchedule.Status.PAUSED, WorkSchedule.Status.REMOVED)) {
				ReflectionTestUtils.setField(target, "status", status);
				code(() -> change(false), HttpStatus.CONFLICT, "DEMO_ROSTER_NOT_EDITABLE");
			}
			ReflectionTestUtils.setField(target, "status", WorkSchedule.Status.OPEN);
			clock = Clock.fixed(target.getPlannedStartAt().toInstant(ZoneOffset.ofHours(9)), ZoneOffset.UTC);
			code(() -> change(false), HttpStatus.CONFLICT, "WORK_ALREADY_STARTED");
			clock = Clock.fixed(target.getPlannedStartAt().toInstant(ZoneOffset.ofHours(9)).minusSeconds(1), ZoneOffset.UTC);
			assertThat(change(false).changed()).isTrue();
		}

		@Test
		@DisplayName("시연 근로자 4 없음·역할 불일치는 409, 고용주 아님은 403")
		void accounts() {
			given(members.findByLoginId(login(4))).willReturn(Optional.empty());
			code(() -> change(false), HttpStatus.CONFLICT, "DEMO_ACCOUNT_UNAVAILABLE");
			given(members.findByLoginId(login(4))).willReturn(Optional.of(SelectionFixtures.member(404, MemberRole.EMPLOYER)));
			code(() -> change(false), HttpStatus.CONFLICT, "DEMO_ACCOUNT_UNAVAILABLE");
			given(members.findById(EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.WORKER)));
			assertThatThrownBy(() -> change(false)).isInstanceOf(AccessDeniedException.class);
		}
	}

	@Test
	@DisplayName("farm-demo 전용 선언(4개 클래스)과 READ_COMMITTED 선언, 사례 조회 SQL 범위")
	void declarations() throws Exception {
		for (var type : List.of(DemoWorkCancellationAllFixtureService.class, DemoWorkCancellationAllApi.class,
				DemoWorkCancellationAllErrorHandler.class, DemoWorkCancellationAllRepository.class)) {
			assertThat(type.getAnnotation(Profile.class).value()).as(type.getSimpleName()).containsExactly("farm-demo");
		}
		for (var m : List.of(DemoWorkCancellationAllFixtureService.class.getMethod("prepare", long.class),
				DemoWorkCancellationAllFixtureService.class.getMethod("changeRoster", long.class, long.class, long.class, boolean.class))) {
			assertThat(m.getAnnotation(Transactional.class).isolation()).isEqualTo(Isolation.READ_COMMITTED);
		}
		var sql = DemoWorkCancellationAllRepository.class.getMethod("findCases", long.class, long.class, String.class)
			.getAnnotation(org.springframework.data.jpa.repository.Query.class).value().replaceAll("\\s+", " ");
		assertThat(sql).contains("posting.id = :postingId", "posting.employer_id = :employerId", "posting.title = :marker");
		assertThat(sql.toLowerCase()).doesNotContain("update ", "delete ", "insert ");
		assertThat(LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9)).toLocalDate()).isEqualTo(TODAY);
	}
}
