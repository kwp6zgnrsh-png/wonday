package com.wonday.farm.work.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.work.dto.RecruitmentClosePreviewResponse;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.validation.RecruitmentCloseInput;

// 인원수만 비교하지 않는다. 전화번호·이름·취소 설명 보완은 모집 대상 명단의 변경으로 보지 않는다.
public final class RecruitmentCloseTargets {
    private RecruitmentCloseTargets() {}

    public static Snapshot snapshot(long employerId, WorkSchedule schedule, List<JobApplication> applications,
            List<WorkAssignment> assignments, List<WorkChange> changes) {
        if (schedule.getId() == null || schedule.getStatus() == null || schedule.getJobPosting() == null
                || schedule.getJobPosting().getId() == null) throw RecruitmentCloseException.unavailable();
        Map<Long, JobApplication> appById = new HashMap<>();
        var workers = new HashSet<Long>();
        for (var app : applications) {
            if (app.getId() == null || app.getId() <= 0 || !app.isCurrent()
                    || app.getWorkScheduleId() != schedule.getId() || app.getWorkerId() <= 0
                    || app.getApplicationRound() <= 0 || !workers.add(app.getWorkerId())
                    || appById.put(app.getId(), app) != null) throw RecruitmentCloseException.unavailable();
        }
        Map<Long, WorkAssignment> assignmentByApp = new HashMap<>();
        var assignmentIds = new HashSet<Long>();
        for (var assignment : assignments) {
            if (assignment.getId() == null || assignment.getId() <= 0 || !appById.containsKey(assignment.getApplicationId())
                    || !assignmentIds.add(assignment.getId())
                    || assignmentByApp.put(assignment.getApplicationId(), assignment) != null) throw RecruitmentCloseException.unavailable();
        }
        Map<Long, WorkChange> changeByAssignment = new HashMap<>();
        for (var change : changes) {
            if (change.getId() == null || !assignmentIds.contains(change.getAssignmentId())
                    || changeByAssignment.put(change.getAssignmentId(), change) != null) throw RecruitmentCloseException.unavailable();
        }

        var canonical = new StringBuilder();
        var posting = schedule.getJobPosting();
        part(canonical, "recruitment-close-targets-v1"); part(canonical, employerId);
        part(canonical, posting.getId()); part(canonical, schedule.getId()); part(canonical, schedule.getStatus());
        part(canonical, schedule.getRecruitmentClosureId()); part(canonical, schedule.getTermsVersion());
        part(canonical, schedule.getWorkDate()); part(canonical, posting.getTimeZone());
        part(canonical, schedule.getPlannedStartAt()); part(canonical, schedule.getPlannedEndAt());
        part(canonical, schedule.getBreakStartAt()); part(canonical, schedule.getBreakEndAt());
        part(canonical, posting.getHeadcount()); part(canonical, posting.getDailyWage());
        part(canonical, posting.getWorkLocation()); part(canonical, posting.getLatitude()); part(canonical, posting.getLongitude());
        part(canonical, posting.getCropCode()); part(canonical, posting.getWorkTypeCode());

        long confirmed = 0, pending = 0;
        var entries = new ArrayList<Entry>();
        for (var app : applications.stream().sorted(Comparator.comparing(JobApplication::getId)).toList()) {
            var assignment = assignmentByApp.get(app.getId());
            var change = assignment == null ? null : changeByAssignment.get(assignment.getId());
            String state = state(app, assignment, change);
            if (assignment != null && !"CANCELLED".equals(state)) confirmed++;
            if ("PENDING".equals(state)) pending++;
            part(canonical, app.getId()); part(canonical, app.getWorkerId()); part(canonical, app.getApplicationRound());
            part(canonical, app.getStatus()); part(canonical, app.getNotSelectedReasonCode());
            part(canonical, app.getRecruitmentClosureId()); part(canonical, assignment == null ? null : assignment.getId());
            part(canonical, state);
            if (assignment != null) {
                part(canonical, assignment.getAgreedTermsVersion()); part(canonical, assignment.getAgreedTimeZone());
                part(canonical, assignment.getAgreedStartAt()); part(canonical, assignment.getAgreedEndAt());
                part(canonical, assignment.getCompletedAtUtc()); part(canonical, assignment.getCompletedBy());
            }
            part(canonical, change == null ? null : change.getId());
            entries.add(new Entry(app, assignment, state));
        }
        return new Snapshot(RecruitmentCloseInput.hash(canonical), List.copyOf(entries), confirmed, pending);
    }

    private static String state(JobApplication app, WorkAssignment assignment, WorkChange change) {
        if (assignment == null) {
            if ("PENDING".equals(app.getStatus()) || "NOT_SELECTED".equals(app.getStatus())) return app.getStatus();
            throw conflict();
        }
        if (!"SELECTED".equals(app.getStatus())) throw conflict();
        boolean completed = assignment.getCompletedAtUtc() != null;
        if (completed != (assignment.getCompletedBy() != null) || (completed && change != null)) {
            throw RecruitmentCloseException.unavailable();
        }
        if (completed) return "COMPLETED";
        if (change == null) return "CONFIRMED";
        if (change.getChangeType() == null) throw RecruitmentCloseException.unavailable();
        return change.getChangeType().name();
    }
    private static RecruitmentCloseException conflict() {
        return RecruitmentCloseException.conflict("WORK_STATE_CONFLICT", "지원과 확정 근무 상태를 확인해 주세요.");
    }
    private static void part(StringBuilder value, Object part) { RecruitmentCloseInput.part(value, part); }

    public record Entry(JobApplication application, WorkAssignment assignment, String workStatus) {
        public RecruitmentClosePreviewResponse.Target view() {
            return new RecruitmentClosePreviewResponse.Target(application.getId(), application.getWorkerId(),
                application.getApplicationRound(), application.getStatus(), assignment == null ? null : assignment.getId(), workStatus);
        }
    }
    public record Snapshot(String version, List<Entry> entries, long confirmedCount, long pendingCount) {}
}
