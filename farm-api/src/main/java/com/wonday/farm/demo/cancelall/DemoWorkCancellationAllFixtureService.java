package com.wonday.farm.demo.cancelall;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.application.repository.JobApplicationRepository;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.change.repository.WorkCancellationRequestLockRepository;
import com.wonday.farm.change.service.WorkChangeRecorder;
import com.wonday.farm.insurance.service.InsuranceTime;
import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.dto.TermsVersionRequest;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkSelectionRepository;
import com.wonday.farm.work.service.WorkSelectionService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Profile("farm-demo")
@Service
public class DemoWorkCancellationAllFixtureService {
    private static final ZoneOffset OFFSET = ZoneOffset.ofHours(9);
    private static final List<String> TYPES = List.of("NORMAL", "TARGET_CHANGED", "EMPTY", "ALL_CANCELLED", "STARTED");
    private static final Pattern MARKER = Pattern.compile(
        "\\[CHANGE-05 시연·고용주 ([1-9][0-9]*)·([0-9]{4}-[0-9]{2}-[0-9]{2})·([0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12})\\]");
    private final MemberRepository members;
    private final PasswordEncoder encoder;
    private final WorkCancellationRequestLockRepository requestLocks;
    private final JobPostingRepository postings;
    private final WorkScheduleRepository schedules;
    private final JobApplicationRepository applications;
    private final WorkSelectionRepository assignments;
    private final WorkChangeRecorder recorder;
    private final WorkSelectionService selection;
    private final DemoWorkCancellationAllRepository fixtures;
    private final Clock clock;

    public DemoWorkCancellationAllFixtureService(MemberRepository members, PasswordEncoder encoder,
            WorkCancellationRequestLockRepository requestLocks, JobPostingRepository postings,
            WorkScheduleRepository schedules, JobApplicationRepository applications, WorkSelectionRepository assignments,
            WorkChangeRecorder recorder, WorkSelectionService selection, DemoWorkCancellationAllRepository fixtures,
            @Qualifier("insuranceChangeClock") Clock clock) {
        this.members = members; this.encoder = encoder; this.requestLocks = requestLocks; this.postings = postings;
        this.schedules = schedules; this.applications = applications; this.assignments = assignments;
        this.recorder = recorder; this.selection = selection; this.fixtures = fixtures; this.clock = clock;
    }

    // 준비할 때마다 별도 가상 공고를 추가한다. 이전 성공 기록·사유·근무를 지우거나 초기화하지 않는다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FixtureResponse prepare(long employerId) {
        var employer = requireEmployer(employerId);
        lockEmployer(employerId);
        var instant = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var basisDay = LocalDate.ofInstant(instant, OFFSET);
        var worker = members.findByLoginId("demo-worker").filter(member -> member.memberRole().orElse(null) == MemberRole.WORKER)
            .orElseThrow(DemoWorkCancellationAllFixtureService::accountUnavailable);
        var second = fakeWorker(employerId, 2);
        var third = fakeWorker(employerId, 3);
        var fourth = fakeWorker(employerId, 4);
        String marker = "[CHANGE-05 시연·고용주 " + employerId + "·" + basisDay + "·" + UUID.randomUUID() + "]";
        var dates = dates(basisDay);
        var conditions = TYPES.stream().map(type -> day(dates.get(type))).toList();
        var request = new CreateJobPostingRequest(marker, "실제 모집이 아닌 날짜 전체 취소 시연용 가상 공고입니다.",
            "FC03030100030103", "0003", "CHANGE-05 가상 작업지", new BigDecimal("37.000000"),
            new BigDecimal("127.000000"), "GMT+9", 4, 120000L, conditions, "OPEN_FIELD_HARVEST");
        var posting = postings.saveAndFlush(new JobPosting(employer, request));
        var saved = schedules.saveAllAndFlush(conditions.stream().map(value -> new WorkSchedule(posting, value)).toList());
        for (int index = 0; index < TYPES.size(); index++) {
            var type = TYPES.get(index);
            var schedule = saved.get(index);
            switch (type) {
                case "NORMAL" -> {
                    confirm(worker, schedule, instant);
                    confirm(second, schedule, instant);
                    cancelExisting(employerId, confirm(third, schedule, instant));
                    pending(fourth, schedule, instant);
                }
                case "TARGET_CHANGED" -> { confirm(worker, schedule, instant); pending(second, schedule, instant); }
                case "EMPTY" -> { }
                case "ALL_CANCELLED" -> {
                    cancelExisting(employerId, confirm(worker, schedule, instant));
                    cancelExisting(employerId, confirm(second, schedule, instant));
                }
                case "STARTED" -> confirm(worker, schedule, instant);
                default -> throw WorkCancellationAllException.unavailable();
            }
        }
        // 응답 분류도 요청에서 고정한 날짜를 사용해 자정 경계의 누락을 막는다.
        var rows = fixtures.findCases(employerId, posting.getId(), marker).stream().map(row -> {
            var type = TYPES.stream().filter(value -> dates.get(value).equals(row.getWorkDate())).findFirst()
                .orElseThrow(WorkCancellationAllException::unavailable);
            return new FixtureCase(type, label(type), row.getWorkScheduleId(), row.getWorkDate(), row.getRecruitmentStatus());
        }).sorted(Comparator.comparingInt(row -> TYPES.indexOf(row.scenario()))).toList();
        if (rows.size() != TYPES.size() || rows.stream().map(FixtureCase::scenario).distinct().count() != TYPES.size()) {
            throw WorkCancellationAllException.unavailable();
        }
        return new FixtureResponse(true, posting.getId(), rows);
    }

    // 확인값을 오래된 상태로 유지한 화면에서 이 요청을 보낸 뒤 정식 취소의 409를 확인한다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MutationResponse changeRoster(long employerId, long postingId, long scheduleId, boolean select) {
        requireEmployer(employerId);
        lockEmployer(employerId);
        var posting = postings.findOwnedForUpdate(postingId, employerId).orElseThrow(() ->
            WorkCancellationAllException.missing("JOB_POSTING_NOT_FOUND", "본인 시연 공고를 찾을 수 없습니다."));
        var marker = MARKER.matcher(posting.getTitle());
        if (!marker.matches() || !marker.group(1).equals(Long.toString(employerId))) throw fixtureMissing();
        LocalDate basisDay;
        try { basisDay = LocalDate.parse(marker.group(2)); }
        catch (java.time.DateTimeException exception) { throw fixtureMissing(); }
        var schedule = schedules.findByIdAndJobPosting_Id(scheduleId, postingId).orElseThrow(DemoWorkCancellationAllFixtureService::fixtureMissing);
        if (!schedule.getWorkDate().equals(dates(basisDay).get("TARGET_CHANGED"))) throw fixtureMissing();
        if (schedule.getStatus() != WorkSchedule.Status.OPEN) {
            throw WorkCancellationAllException.conflict("DEMO_ROSTER_NOT_EDITABLE", "명단 변경 사례가 이미 종료되었습니다. 새 시연 세트를 준비해 주세요.");
        }
        var instant = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (!instant.isBefore(InsuranceTime.local(schedule.getPlannedStartAt(), InsuranceTime.zone(posting.getTimeZone())).toInstant())) {
            throw WorkCancellationAllException.conflict("WORK_ALREADY_STARTED", "시연 근무가 시작되었습니다. 새 시연 세트를 준비해 주세요.");
        }
        var worker = members.findByLoginId(fakeLogin(employerId, 4))
            .filter(member -> member.memberRole().orElse(null) == MemberRole.WORKER)
            .orElseThrow(DemoWorkCancellationAllFixtureService::accountUnavailable);
        var app = applications.findCurrentForUpdate(worker.getId(), scheduleId).orElse(null);
        boolean created = app == null;
        if (created) {
            int lastRound = applications.maxRound(worker.getId(), scheduleId);
            if (lastRound < 0 || lastRound == Integer.MAX_VALUE) throw WorkCancellationAllException.unavailable();
            app = applications.saveAndFlush(new JobApplication(worker.getId(), scheduleId, lastRound + 1,
                schedule.getTermsVersion(), LocalDateTime.ofInstant(instant, ZoneOffset.UTC)));
        }
        Long assignmentId = null;
        boolean changed = created;
        if (select) {
            var result = selection.select(employerId, postingId, scheduleId, app.getId(), new TermsVersionRequest(schedule.getTermsVersion()));
            assignmentId = result.body().assignmentId();
            changed = created || !result.replayed();
        }
        return new MutationResponse(changed, postingId, scheduleId, app.getId(), app.getStatus(), assignmentId);
    }

    private Member requireEmployer(long employerId) {
        return members.findById(employerId).filter(member -> member.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
    }

    private void lockEmployer(long employerId) {
        // 정식 전체 취소와 같은 요청 잠금을 먼저 잡는다. 재사용 중인 근무를 먼저 잠그지 않는다.
        requestLocks.ensureExists(employerId);
        requestLocks.lockEmployer(employerId).orElseThrow(WorkCancellationAllException::unavailable);
    }

    private Member fakeWorker(long employerId, int index) {
        String login = fakeLogin(employerId, index);
        var existing = members.findByLoginId(login);
        if (existing.isPresent()) {
            if (existing.get().memberRole().orElse(null) != MemberRole.WORKER) throw accountUnavailable();
            return existing.get();
        }
        // 추가 가상 회원의 비밀번호는 무작위 해시로만 저장한다. 기존 계정의 비밀번호를 변경하거나 응답하지 않는다.
        return members.saveAndFlush(new Member(login, encoder.encode(UUID.randomUUID().toString()),
            "전체취소 시연 근로자 " + index, MemberRole.WORKER));
    }

    private static String fakeLogin(long employerId, int index) { return "demo-cancel-all-" + employerId + "-" + index; }

    private JobApplication pending(Member worker, WorkSchedule schedule, Instant basisInstant) {
        var time = beforeStart(schedule, basisInstant);
        return applications.saveAndFlush(new JobApplication(worker.getId(), schedule.getId(), 1,
            schedule.getTermsVersion(), LocalDateTime.ofInstant(time.minusSeconds(60), ZoneOffset.UTC)));
    }

    private WorkAssignment confirm(Member worker, WorkSchedule schedule, Instant basisInstant) {
        var app = pending(worker, schedule, basisInstant);
        app.select();
        // 과거 시작 사례도 즉시 준비하기 위한 가상 약정이다. 정식 선정 API의 시작 검사는 바꾸지 않는다.
        return assignments.saveAndFlush(new WorkAssignment(app.getId(), schedule,
            LocalDateTime.ofInstant(beforeStart(schedule, basisInstant), ZoneOffset.UTC)));
    }

    private static Instant beforeStart(WorkSchedule schedule, Instant basisInstant) {
        var candidate = basisInstant.minusSeconds(3600);
        var start = schedule.getPlannedStartAt().toInstant(OFFSET).minusSeconds(3600);
        return candidate.isBefore(start) ? candidate : start;
    }

    private void cancelExisting(long employerId, WorkAssignment assignment) {
        recorder.recordValidatedChange(employerId, assignment.getId(), WorkChange.Type.CANCELLED, null,
            WorkChange.Reason.OTHER, null, "[CHANGE-05 시연] 개인 사정으로 먼저 취소");
    }

    private static Map<String, LocalDate> dates(LocalDate day) {
        return Map.of("NORMAL", day.plusDays(1), "TARGET_CHANGED", day.plusDays(2),
            "EMPTY", day.plusDays(3), "ALL_CANCELLED", day.plusDays(4), "STARTED", day.minusDays(1));
    }

    private static CreateJobPostingRequest.Schedule day(LocalDate day) {
        return new CreateJobPostingRequest.Schedule(day, day.atTime(9, 0), day.atTime(17, 0), day.atTime(12, 0), day.atTime(13, 0));
    }

    private static String label(String type) {
        return switch (type) {
            case "NORMAL" -> "기본 전체 취소 · 새 취소 2명·기존 취소 1명·미선정 1명";
            case "TARGET_CHANGED" -> "명단 변경 409 · 대기자 추가·새 선정";
            case "EMPTY" -> "확정자 없음 · 새 취소 0명";
            case "ALL_CANCELLED" -> "전원 이미 취소 · 새 취소 0명";
            case "STARTED" -> "시작 시각 경과 · 전체 409";
            default -> throw WorkCancellationAllException.unavailable();
        };
    }

    private static WorkCancellationAllException fixtureMissing() {
        return WorkCancellationAllException.missing("DEMO_FIXTURE_NOT_FOUND", "본인의 명단 변경용 시연 일정만 사용할 수 있습니다.");
    }
    private static WorkCancellationAllException accountUnavailable() {
        return WorkCancellationAllException.conflict("DEMO_ACCOUNT_UNAVAILABLE", "시연 근로자 계정의 등록·역할을 확인해 주세요.");
    }

    public record FixtureResponse(boolean created, long jobPostingId, List<FixtureCase> cases) {}
    public record FixtureCase(String scenario, String label, long workScheduleId, LocalDate workDate, String recruitmentStatus) {}
    public record MutationResponse(boolean changed, long jobPostingId, long workScheduleId, long applicationId,
        String status, Long assignmentId) {}
}
