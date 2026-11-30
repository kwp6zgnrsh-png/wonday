package com.wonday.farm.demo.changereason;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.application.repository.ApplicationRequestLockRepository;
import com.wonday.farm.application.repository.JobApplicationRepository;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkChangeReasonException;
import com.wonday.farm.change.service.WorkChangeRecorder;
import com.wonday.farm.demo.application.DemoJobApplicationRepository;
import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkSelectionRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Profile("farm-demo")
@Service
public class DemoWorkChangeReasonFixtureService {
    private static final ZoneOffset OFFSET = ZoneOffset.ofHours(9);
    private static final List<String> TYPES = List.of("CANCELLED", "EARLY_ENDED", "NO_CHANGE");
    private final MemberRepository members;
    private final ApplicationRequestLockRepository locks;
    private final DemoJobApplicationRepository lookup;
    private final JobPostingRepository postings;
    private final WorkScheduleRepository schedules;
    private final JobApplicationRepository applications;
    private final WorkSelectionRepository assignments;
    private final WorkChangeRecorder recorder;
    private final DemoWorkChangeReasonRepository fixtures;
    private final Clock clock;

    public DemoWorkChangeReasonFixtureService(MemberRepository members, ApplicationRequestLockRepository locks,
            DemoJobApplicationRepository lookup, JobPostingRepository postings, WorkScheduleRepository schedules,
            JobApplicationRepository applications, WorkSelectionRepository assignments, WorkChangeRecorder recorder,
            DemoWorkChangeReasonRepository fixtures, @Qualifier("insuranceChangeClock") Clock clock) {
        this.members = members; this.locks = locks; this.lookup = lookup; this.postings = postings;
        this.schedules = schedules; this.applications = applications; this.assignments = assignments;
        this.recorder = recorder; this.fixtures = fixtures; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FixtureResponse prepare(long employerId) {
        var employer = members.findById(employerId).filter(member -> member.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
        var worker = members.findByLoginId("demo-worker").filter(member -> member.memberRole().orElse(null) == MemberRole.WORKER)
            .orElseThrow(() -> new WorkChangeReasonException(org.springframework.http.HttpStatus.CONFLICT,
                "DEMO_ACCOUNT_UNAVAILABLE", "farm-demo의 demo-worker 계정을 확인해 주세요."));
        locks.ensureExists(worker.getId());
        locks.lockWorker(worker.getId()).orElseThrow(WorkChangeReasonException::unavailable);

        // 자정을 지나도 생성과 재조회에 동일한 요청 기준 날짜를 사용한다.
        var instant = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var basisDay = LocalDate.ofInstant(instant, OFFSET);
        String marker = "[CHANGE-04 시연·고용주 " + employerId + "·근로자 " + worker.getId() + "·" + basisDay + "]";
        var existing = lookup.findFixturePosting(employerId, marker);
        if (existing.isPresent()) return response(false, existing.get(), employerId, worker.getId(), marker, basisDay);

        var dates = dates(basisDay);
        var conditions = TYPES.stream().map(type -> day(dates.get(type))).toList();
        var request = new CreateJobPostingRequest(marker, "실제 모집이 아닌 변경 사유 보완 시연용 가상 공고입니다.",
            "FC03030100030103", "0003", "CHANGE-04 가상 작업지", new BigDecimal("37.000000"),
            new BigDecimal("127.000000"), "GMT+9", 1, 120000L, conditions, "OPEN_FIELD_HARVEST");
        var posting = postings.saveAndFlush(new JobPosting(employer, request));
        var saved = schedules.saveAllAndFlush(conditions.stream().map(value -> new WorkSchedule(posting, value)).toList());
        for (int index = 0; index < TYPES.size(); index++) {
            var type = TYPES.get(index);
            var schedule = saved.get(index);
            var confirmedAt = schedule.getPlannedStartAt().toInstant(OFFSET).minusSeconds(86400);
            var app = applications.saveAndFlush(new JobApplication(worker.getId(), schedule.getId(), 1,
                schedule.getTermsVersion(), LocalDateTime.ofInstant(confirmedAt.minusSeconds(3600), ZoneOffset.UTC)));
            app.select();
            var assignment = assignments.saveAndFlush(new WorkAssignment(app.getId(), schedule,
                LocalDateTime.ofInstant(confirmedAt, ZoneOffset.UTC)));
            if (!"NO_CHANGE".equals(type)) {
                // 과거 조기 종료도 바로 보완할 수 있도록 내부 시연용 기록 경로를 사용한다.
                // 정식 취소·조기 종료 API의 신규 입력 기한이나 권한은 변경하지 않는다.
                recorder.recordValidatedChange(employerId, assignment.getId(),
                    "CANCELLED".equals(type) ? WorkChange.Type.CANCELLED : WorkChange.Type.EARLY_ENDED,
                    "EARLY_ENDED".equals(type) ? schedule.getWorkDate().atTime(14, 0).atOffset(OFFSET) : null,
                    WorkChange.Reason.WEATHER, WorkChange.WeatherReason.RAIN, "[CHANGE-04 시연] 최초 기상 사유");
            }
        }
        return response(true, posting.getId(), employerId, worker.getId(), marker, basisDay);
    }

    private FixtureResponse response(boolean created, long postingId, long employerId, long workerId,
            String marker, LocalDate basisDay) {
        var dates = dates(basisDay);
        var rows = fixtures.findCases(postingId, employerId, workerId, marker).stream().map(row -> {
            var type = TYPES.stream().filter(value -> dates.get(value).equals(row.getWorkDate())).findFirst()
                .orElseThrow(WorkChangeReasonException::unavailable);
            return new FixtureCase(type, label(type), row.getAssignmentId(), row.getWorkScheduleId(),
                row.getChangeType() == null ? "CONFIRMED" : row.getChangeType());
        }).sorted(Comparator.comparingInt(value -> TYPES.indexOf(value.scenario()))).toList();
        // 총 건수만 같아도 한 사례가 중복되고 다른 사례가 누락될 수 있다.
        // 위 분류에서 허용한 세 종류가 각각 한 번씩 있어야 준비 성공이다.
        if (rows.size() != TYPES.size()
                || rows.stream().map(FixtureCase::scenario).distinct().count() != TYPES.size()) {
            throw WorkChangeReasonException.unavailable();
        }
        return new FixtureResponse(created, postingId, workerId, rows);
    }

    private static Map<String, LocalDate> dates(LocalDate day) {
        return Map.of("CANCELLED", day.plusDays(1), "EARLY_ENDED", day.minusDays(3), "NO_CHANGE", day.plusDays(2));
    }

    private static CreateJobPostingRequest.Schedule day(LocalDate date) {
        return new CreateJobPostingRequest.Schedule(date, date.atTime(9, 0), date.atTime(17, 0),
            date.atTime(12, 0), date.atTime(13, 0));
    }

    private static String label(String type) {
        return switch (type) {
            case "CANCELLED" -> "취소 기록 · 사유 보완·동일 내용·409";
            case "EARLY_ENDED" -> "과거 조기 종료 · 기한 없이 사유 보완";
            case "NO_CHANGE" -> "변경 기록 없음 · 조회 404";
            default -> throw WorkChangeReasonException.unavailable();
        };
    }

    public record FixtureResponse(boolean created, long jobPostingId, long workerId, List<FixtureCase> cases) {}
    public record FixtureCase(String scenario, String label, long assignmentId, long workScheduleId, String workStatus) {}
}
