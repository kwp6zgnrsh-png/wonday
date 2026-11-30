package com.wonday.farm.demo.recruitmentclose;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.repository.RecruitmentCloseTargetsRepository;
import com.wonday.farm.work.service.RecruitmentCloseTargets;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 화면 메모리의 응답과 별개로 실제 저장 이력·지원 연결을 다시 읽는 데모 전용 조회다.
@Profile("farm-demo")
@Service
public class DemoRecruitmentCloseQueryService {
    private final MemberRepository members;
    private final RecruitmentCloseTargetsRepository targets;
    private final DemoRecruitmentCloseRepository history;

    public DemoRecruitmentCloseQueryService(MemberRepository members, RecruitmentCloseTargetsRepository targets,
            DemoRecruitmentCloseRepository history) {
        this.members = members; this.targets = targets; this.history = history;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HistoryResponse find(long employerId, long postingId, long scheduleId) {
        if (employerId <= 0 || postingId <= 0 || scheduleId <= 0) throw RecruitmentCloseException.invalid();
        members.findById(employerId).filter(member -> member.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
        var schedule = targets.findOwnedSchedule(employerId, postingId, scheduleId).orElseThrow(() ->
            RecruitmentCloseException.missing("WORK_SCHEDULE_NOT_FOUND", "본인 공고의 일정을 찾을 수 없습니다."));
        var apps = targets.findCurrent(scheduleId);
        var appIds = apps.stream().map(JobApplication::getId).toList();
        var assigned = appIds.isEmpty() ? List.<WorkAssignment>of() : targets.findAssignments(appIds);
        var assignmentIds = assigned.stream().map(WorkAssignment::getId).toList();
        var changes = assignmentIds.isEmpty() ? List.<WorkChange>of() : targets.findChanges(assignmentIds);
        var snapshot = RecruitmentCloseTargets.snapshot(employerId, schedule, apps, assigned, changes);
        var items = history.findHistory(employerId, postingId, scheduleId).stream().map(item -> {
            if (item.getId() == null || item.getId() <= 0 || item.getClosedAtUtc() == null
                    || item.getEmployerId() != employerId || item.getJobPostingId() != postingId
                    || item.getWorkScheduleId() != scheduleId || item.getConfirmedCount() < 0 || item.getNotSelectedCount() < 0) {
                throw RecruitmentCloseException.unavailable();
            }
            return new HistoryItem(item.getId(), item.getEmployerId(), item.getPreviousStatus(),
                item.getClosedAtUtc().atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)),
                item.getConfirmedCount(), item.getNotSelectedCount());
        }).toList();
        Long current = schedule.getStatus() == WorkSchedule.Status.CLOSED ? schedule.getRecruitmentClosureId() : null;
        if (current != null && items.stream().noneMatch(item -> current.equals(item.closureId()))) {
            throw RecruitmentCloseException.unavailable();
        }
        var applications = snapshot.entries().stream().map(entry -> new ApplicationItem(entry.application().getId(),
            entry.application().getWorkerId(), entry.application().getApplicationRound(), entry.application().getStatus(),
            entry.application().getNotSelectedReasonCode(), entry.application().getRecruitmentClosureId(),
            entry.assignment() == null ? null : entry.assignment().getId(), entry.workStatus())).toList();
        return new HistoryResponse(postingId, scheduleId, schedule.getStatus(), current, items, applications);
    }

    public record HistoryResponse(long jobPostingId, long workScheduleId, WorkSchedule.Status recruitmentStatus,
        Long currentClosureId, List<HistoryItem> items, List<ApplicationItem> applications) {}
    public record HistoryItem(Long closureId, long employerId, WorkSchedule.Status previousStatus,
        @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
        OffsetDateTime closedAt, long confirmedCount, long notSelectedCount) {}
    public record ApplicationItem(long applicationId, long workerId, int applicationRound, String applicationStatus,
        String notSelectedReasonCode, Long closureId, Long assignmentId, String workStatus) {}
}
