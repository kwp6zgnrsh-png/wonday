package com.wonday.farm.work.testsupport;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.insurance.testsupport.InsuranceFixtures;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.dto.RecruitmentCloseRequest;
import com.wonday.farm.work.entity.RecruitmentCloseReceipt;
import com.wonday.farm.work.entity.RecruitmentCloseRequestLock;
import com.wonday.farm.work.entity.RecruitmentClosure;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.RecruitmentCloseReceiptRepository;
import com.wonday.farm.work.repository.RecruitmentCloseRequestLockRepository;
import com.wonday.farm.work.repository.RecruitmentCloseTargetsRepository;
import com.wonday.farm.work.repository.RecruitmentClosureRepository;
import com.wonday.farm.work.service.RecruitmentCloseCodec;
import com.wonday.farm.work.service.RecruitmentCloseService;
import org.springframework.test.util.ReflectionTestUtils;

// WORK-05 서비스 단위 테스트용 가상 세계. 저장소는 mock이고 명단·이력·성공 기록은 메모리에 둔다.
// mock의 조회 조건(현재 회차·소유자·정렬)은 실제 JPQL 실행 결과가 아니다. 실제 SQL·잠금·롤백은 검증하지 않는다.
// Long ID는 모두 equals 또는 기본형 비교로 찾는다(객체 == 비교 금지).
public final class RecruitmentCloseWorld {
	public static final String KEY = "f47ac10b-58cc-4372-a567-0e02b2c3d479";
	public static final String KEY2 = "9b2c4f1e-7d3a-4c5b-8e6f-0a1b2c3d4e5f";
	// 일정 시작: 2026-12-10 09:00 GMT+9. 현재는 시작 전.
	public static final Instant NOW = Instant.parse("2026-12-05T03:04:05.123456789Z");
	public static final LocalDateTime NOW_UTC = LocalDateTime.parse("2026-12-05T03:04:05.123456");

	public final long employer, postingId, scheduleId;
	public final MemberRepository members = mock(MemberRepository.class);
	public final JobPostingRepository postings = mock(JobPostingRepository.class);
	public final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	public final RecruitmentCloseTargetsRepository targets = mock(RecruitmentCloseTargetsRepository.class);
	public final RecruitmentCloseRequestLockRepository requestLocks = mock(RecruitmentCloseRequestLockRepository.class);
	public final RecruitmentClosureRepository closures = mock(RecruitmentClosureRepository.class);
	public final RecruitmentCloseReceiptRepository receipts = mock(RecruitmentCloseReceiptRepository.class);
	public final RecruitmentCloseCodec codec = new RecruitmentCloseCodec();
	public final MutableClock clock = new MutableClock(NOW);
	public final RecruitmentCloseService service;

	public final JobPosting posting;
	public final WorkSchedule schedule;
	public final List<JobApplication> apps = new ArrayList<>();
	public final List<WorkAssignment> assignments = new ArrayList<>();
	public final List<WorkChange> existing = new ArrayList<>();
	public final List<RecruitmentClosure> storedClosures = new ArrayList<>();
	public final List<RecruitmentCloseReceipt> storedReceipts = new ArrayList<>();
	private final AtomicLong closureIds = new AtomicLong(900);

	public static final class MutableClock extends Clock {
		public Instant now;
		public int reads;
		MutableClock(Instant now) { this.now = now; }
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		@Override public Instant instant() { reads++; return now; }
	}

	public RecruitmentCloseWorld() { this(SelectionFixtures.EMPLOYER, SelectionFixtures.POSTING, SelectionFixtures.SCHEDULE); }

	// 큰 ID(Long 캐시 범위 밖)로도 같은 세계를 만들 수 있다.
	public RecruitmentCloseWorld(long employer, long postingId, long scheduleId) {
		this.employer = employer; this.postingId = postingId; this.scheduleId = scheduleId;
		service = new RecruitmentCloseService(members, postings, schedules, targets, requestLocks, closures, receipts, codec, clock);
		posting = SelectionFixtures.posting(4);
		ReflectionTestUtils.setField(posting, "id", postingId);
		ReflectionTestUtils.setField(posting.getEmployer(), "id", employer);
		schedule = SelectionFixtures.schedule(posting, WorkSchedule.Status.OPEN, 3);
		ReflectionTestUtils.setField(schedule, "id", scheduleId);

		given(members.findById(employer)).willReturn(Optional.of(SelectionFixtures.member(employer, MemberRole.EMPLOYER)));
		given(targets.findOwnedSchedule(employer, postingId, scheduleId)).willAnswer(i -> Optional.of(schedule));
		given(targets.findCurrent(scheduleId)).willAnswer(i -> current());
		given(targets.findCurrentForUpdate(scheduleId)).willAnswer(i -> current());
		given(targets.findAssignments(any())).willAnswer(i -> assignmentsOf(i.getArgument(0)));
		given(targets.findAssignmentsForUpdate(any())).willAnswer(i -> assignmentsOf(i.getArgument(0)));
		given(targets.findChanges(any())).willAnswer(i -> changesOf(i.getArgument(0)));
		given(targets.findChangesForUpdate(any())).willAnswer(i -> changesOf(i.getArgument(0)));
		given(postings.findOwnedForUpdate(postingId, employer)).willAnswer(i -> Optional.of(posting));
		given(schedules.findByIdAndJobPosting_Id(scheduleId, postingId)).willAnswer(i -> Optional.of(schedule));
		given(requestLocks.lockEmployer(anyLong())).willReturn(Optional.of(mock(RecruitmentCloseRequestLock.class)));
		given(closures.saveAndFlush(any())).willAnswer(i -> {
			RecruitmentClosure closure = i.getArgument(0);
			ReflectionTestUtils.setField(closure, "id", closureIds.incrementAndGet());
			storedClosures.add(closure);
			return closure;
		});
		given(closures.findById(anyLong())).willAnswer(i -> storedClosures.stream()
			.filter(c -> c.getId().equals(i.<Long>getArgument(0))).findFirst());
		given(receipts.findByEmployerIdAndRequestKey(anyLong(), anyString())).willAnswer(i -> storedReceipts.stream()
			.filter(r -> r.getEmployerId() == i.<Long>getArgument(0).longValue() && r.getRequestKey().equals(i.getArgument(1))).findFirst());
		given(receipts.saveAndFlush(any())).willAnswer(i -> {
			RecruitmentCloseReceipt receipt = i.getArgument(0);
			storedReceipts.add(receipt);
			return receipt;
		});
	}

	private List<JobApplication> current() {
		return apps.stream().filter(JobApplication::isCurrent).sorted(Comparator.comparing(JobApplication::getId)).toList();
	}
	private List<WorkAssignment> assignmentsOf(Collection<Long> appIds) {
		return assignments.stream().filter(a -> appIds.contains(a.getApplicationId())).sorted(Comparator.comparing(WorkAssignment::getId)).toList();
	}
	private List<WorkChange> changesOf(Collection<Long> assignmentIds) {
		return existing.stream().filter(c -> assignmentIds.contains(c.getAssignmentId())).sorted(Comparator.comparing(WorkChange::getAssignmentId)).toList();
	}

	// ── 명단 구성 도우미 ──
	public JobApplication app(long id, long workerId, int round, String status, boolean current) {
		var app = new JobApplication(workerId, scheduleId, round, 3, LocalDateTime.parse("2026-11-20T01:02:03.456789"));
		ReflectionTestUtils.setField(app, "id", id);
		ReflectionTestUtils.setField(app, "status", status);
		ReflectionTestUtils.setField(app, "current", current);
		apps.add(app);
		return app;
	}
	public WorkAssignment confirm(long appId, long assignmentId) {
		var assignment = new WorkAssignment(appId, schedule, LocalDateTime.parse("2026-11-21T00:00:00"));
		ReflectionTestUtils.setField(assignment, "id", assignmentId);
		assignments.add(assignment);
		return assignment;
	}
	public WorkChange change(long changeId, long assignmentId, WorkChange.Type type, long sourceVersion, String detail) {
		var change = InsuranceFixtures.change(changeId, assignmentId, type, WorkChange.Reason.OTHER, null, detail,
			LocalDateTime.parse("2026-12-01T00:00:00.000001"), LocalDateTime.parse("2026-12-01T00:00:00.000001"));
		ReflectionTestUtils.setField(change, "sourceVersion", sourceVersion);
		existing.add(change);
		return change;
	}
	public JobApplication find(long id) { return apps.stream().filter(a -> a.getId().equals(id)).findFirst().orElseThrow(); }

	// 기본 사례: 정상 확정 2명(8001 회차 2·8002), 기존 취소 1명(8003), 대기 1명(8004),
	// 기존 작업취소 미선정 1명(8005), 과거 회차 대기 1건(7990, 같은 근로자 14의 이전 회차)
	public RecruitmentCloseWorld normal() {
		app(8001, 11, 2, "SELECTED", true); confirm(8001, 7001);
		app(8002, 12, 1, "SELECTED", true); confirm(8002, 7002);
		app(8003, 13, 1, "SELECTED", true); confirm(8003, 7003); change(9003, 7003, WorkChange.Type.CANCELLED, 2, "개인 사정");
		app(8004, 14, 2, "PENDING", true);
		var rejected = app(8005, 15, 1, "NOT_SELECTED", true);
		ReflectionTestUtils.setField(rejected, "notSelectedReasonCode", "WORK_CANCELLED");
		app(7990, 14, 1, "PENDING", false);
		return this;
	}

	public String version() { return service.preview(employer, postingId, scheduleId).targetsVersion(); }
	public static RecruitmentCloseRequest body(String version) { return new RecruitmentCloseRequest(version); }
	public RecruitmentCloseRequest latest() { return body(version()); }
	public void status(WorkSchedule.Status status) { ReflectionTestUtils.setField(schedule, "status", status); }
}
