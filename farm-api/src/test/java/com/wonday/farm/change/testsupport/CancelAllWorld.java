package com.wonday.farm.change.testsupport;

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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.change.dto.WorkCancellationAllRequest;
import com.wonday.farm.change.entity.WorkCancellationReceipt;
import com.wonday.farm.change.entity.WorkCancellationRequestLock;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.repository.WorkCancellationReceiptRepository;
import com.wonday.farm.change.repository.WorkCancellationRequestLockRepository;
import com.wonday.farm.change.repository.WorkCancellationTargetsRepository;
import com.wonday.farm.change.repository.WorkChangeRepository;
import com.wonday.farm.change.service.WorkCancellationAllCodec;
import com.wonday.farm.change.service.WorkCancellationAllService;
import com.wonday.farm.insurance.entity.ChangeStream;
import com.wonday.farm.insurance.entity.WorkChangeVersion;
import com.wonday.farm.insurance.repository.ChangeStreamRepository;
import com.wonday.farm.insurance.repository.WorkChangeVersionRepository;
import com.wonday.farm.insurance.testsupport.InsuranceFixtures;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import org.springframework.test.util.ReflectionTestUtils;

// CHANGE-05 서비스 단위 테스트용 가상 세계. 저장소는 mock이고 목록 상태를 메모리에 둔다.
// mock의 조회 조건(현재 회차·소유자)은 실제 JPQL 실행 결과가 아니다. 실제 SQL·잠금·롤백은 검증하지 않는다.
public final class CancelAllWorld {
	public static final long EMPLOYER = SelectionFixtures.EMPLOYER, POSTING = SelectionFixtures.POSTING, SCHEDULE = SelectionFixtures.SCHEDULE;
	public static final String KEY = "550e8400-e29b-41d4-a716-446655440000";
	// 일정·약정 시작: 2026-12-10 09:00 GMT+9 = 2026-12-10T00:00:00Z
	public static final Instant START = Instant.parse("2026-12-10T00:00:00Z");
	public static final Instant NOW = Instant.parse("2026-12-05T03:04:05.123456789Z");
	public static final LocalDateTime NOW_UTC = LocalDateTime.parse("2026-12-05T03:04:05.123456");

	public final MemberRepository members = mock(MemberRepository.class);
	public final JobPostingRepository postings = mock(JobPostingRepository.class);
	public final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	public final WorkCancellationTargetsRepository targets = mock(WorkCancellationTargetsRepository.class);
	public final WorkCancellationRequestLockRepository requestLocks = mock(WorkCancellationRequestLockRepository.class);
	public final WorkCancellationReceiptRepository receipts = mock(WorkCancellationReceiptRepository.class);
	public final ChangeStreamRepository streams = mock(ChangeStreamRepository.class);
	public final WorkChangeRepository changes = mock(WorkChangeRepository.class);
	public final WorkChangeVersionRepository versions = mock(WorkChangeVersionRepository.class);
	public final WorkCancellationAllCodec codec = new WorkCancellationAllCodec();
	public final MutableClock clock = new MutableClock(NOW);
	public final WorkCancellationAllService service = new WorkCancellationAllService(members, postings, schedules, targets,
		requestLocks, receipts, streams, changes, versions, codec, clock);

	public final JobPosting posting = SelectionFixtures.posting(4);
	public final WorkSchedule schedule = SelectionFixtures.schedule(posting, WorkSchedule.Status.OPEN, 3);
	public final List<JobApplication> apps = new ArrayList<>();
	public final List<WorkAssignment> assignments = new ArrayList<>();
	public final List<WorkChange> existing = new ArrayList<>();
	public final Map<Long, ChangeStream> streamByWorker = new HashMap<>();
	public final List<WorkChange> savedChanges = new ArrayList<>();
	public final List<WorkChangeVersion> savedVersions = new ArrayList<>();
	public final List<WorkCancellationReceipt> storedReceipts = new ArrayList<>();
	private final AtomicLong changeIds = new AtomicLong(9100);

	public static final class MutableClock extends Clock {
		public Instant now;
		public int reads;
		MutableClock(Instant now) { this.now = now; }
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		@Override public Instant instant() { reads++; return now; }
	}

	public CancelAllWorld() {
		given(members.findById(EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.EMPLOYER)));
		given(targets.findOwnedSchedule(EMPLOYER, POSTING, SCHEDULE)).willAnswer(i -> Optional.of(schedule));
		given(targets.findCurrent(SCHEDULE)).willAnswer(i -> current());
		given(targets.findCurrentForUpdate(SCHEDULE)).willAnswer(i -> current());
		given(targets.findAssignmentReferences(any())).willAnswer(i -> assignmentsOf(i.getArgument(0)).stream()
			.map(a -> (WorkCancellationTargetsRepository.AssignmentReference) new Ref(a.getId(), a.getApplicationId())).toList());
		given(targets.findAssignments(any())).willAnswer(i -> assignmentsOf(i.getArgument(0)));
		given(targets.findAssignmentsForUpdate(any())).willAnswer(i -> assignmentsOf(i.getArgument(0)));
		given(targets.findChanges(any())).willAnswer(i -> changesOf(i.getArgument(0)));
		given(targets.findChangesForUpdate(any())).willAnswer(i -> changesOf(i.getArgument(0)));
		given(postings.findOwnedForUpdate(POSTING, EMPLOYER)).willAnswer(i -> Optional.of(posting));
		given(schedules.findByIdAndJobPosting_Id(SCHEDULE, POSTING)).willAnswer(i -> Optional.of(schedule));
		given(requestLocks.lockEmployer(anyLong())).willReturn(Optional.of(mock(WorkCancellationRequestLock.class)));
		given(streams.lockWorker(anyLong())).willAnswer(i -> Optional.of(streamByWorker.computeIfAbsent(i.getArgument(0),
			w -> InsuranceFixtures.stream(w, 0))));
		given(changes.saveAndFlush(any())).willAnswer(i -> {
			WorkChange change = i.getArgument(0);
			ReflectionTestUtils.setField(change, "id", changeIds.incrementAndGet());
			savedChanges.add(change);
			return change;
		});
		given(versions.saveAllAndFlush(any())).willAnswer(i -> {
			List<WorkChangeVersion> list = new ArrayList<>(i.<Collection<WorkChangeVersion>>getArgument(0));
			savedVersions.addAll(list);
			return list;
		});
		given(receipts.findByEmployerIdAndRequestKey(anyLong(), anyString())).willAnswer(i -> storedReceipts.stream()
			.filter(r -> r.getEmployerId() == i.<Long>getArgument(0) && r.getRequestKey().equals(i.getArgument(1))).findFirst());
		given(receipts.saveAndFlush(any())).willAnswer(i -> {
			WorkCancellationReceipt receipt = i.getArgument(0);
			storedReceipts.add(receipt);
			return receipt;
		});
	}

	private record Ref(long getAssignmentId, long getApplicationId) implements WorkCancellationTargetsRepository.AssignmentReference {}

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
		var app = new JobApplication(workerId, SCHEDULE, round, 3, LocalDateTime.parse("2026-11-20T01:02:03.456789"));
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

	// 기본 사례: 정상 확정 2명(8001 회차 2·8002), 기존 취소 1명(8003), 대기 1명(8004), 기존 미선정 1명(8005), 과거 회차 1건(7990)
	public CancelAllWorld normal() {
		app(8001, 11, 2, "SELECTED", true); confirm(8001, 7001);
		app(8002, 12, 1, "SELECTED", true); confirm(8002, 7002);
		app(8003, 13, 1, "SELECTED", true); confirm(8003, 7003); change(9003, 7003, WorkChange.Type.CANCELLED, 2, "개인 사정");
		app(8004, 14, 1, "PENDING", true);
		app(8005, 15, 1, "NOT_SELECTED", true);
		app(7990, 11, 1, "SELECTED", false); confirm(7990, 6990);
		return this;
	}

	public String version() { return service.preview(EMPLOYER, POSTING, SCHEDULE).targetsVersion(); }
	public static WorkCancellationAllRequest body(String version, String reason, String weather, String detail) {
		return new WorkCancellationAllRequest(version, reason, weather, detail);
	}
	public WorkCancellationAllRequest rain() { return body(version(), "WEATHER", "RAIN", "강수로 전체 취소"); }
}
