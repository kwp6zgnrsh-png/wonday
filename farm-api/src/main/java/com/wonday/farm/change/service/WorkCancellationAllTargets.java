package com.wonday.farm.change.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.change.dto.WorkCancellationAllPreviewResponse;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.change.validation.WorkCancellationAllInput;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.work.entity.WorkAssignment;

// 명단 확인값에는 현재 회차의 ID·상태와 일정 조건을 넣는다. 단순 인원수 비교가 아니다.
// 사유 설명만 보완된 기존 취소는 대상 명단 변경이 아니므로 sourceVersion·설명은 넣지 않는다.
public final class WorkCancellationAllTargets {
    private WorkCancellationAllTargets() {}

    public static Snapshot snapshot(long employerId, WorkSchedule schedule, List<JobApplication> applications,
            List<WorkAssignment> assignments, List<WorkChange> changes) {
        Map<Long, JobApplication> appById = new HashMap<>();
        var workers = new HashSet<Long>();
        for (var app : applications) {
            if (app.getId() == null || app.getId() <= 0 || !app.isCurrent()
                    || app.getWorkScheduleId() != schedule.getId() || app.getWorkerId() <= 0
                    || app.getApplicationRound() <= 0 || !workers.add(app.getWorkerId())
                    || appById.put(app.getId(), app) != null) throw WorkCancellationAllException.unavailable();
        }
        Map<Long, WorkAssignment> assignmentByApp = new HashMap<>();
        var assignmentIds = new HashSet<Long>();
        for (var assignment : assignments) {
            if (assignment.getId() == null || assignment.getId() <= 0 || !appById.containsKey(assignment.getApplicationId())
                    || !assignmentIds.add(assignment.getId())
                    || assignmentByApp.put(assignment.getApplicationId(), assignment) != null) {
                throw WorkCancellationAllException.unavailable();
            }
        }
        Map<Long, WorkChange> changeByAssignment = new HashMap<>();
        for (var change : changes) {
            if (!assignmentIds.contains(change.getAssignmentId())
                    || changeByAssignment.put(change.getAssignmentId(), change) != null) {
                throw WorkCancellationAllException.unavailable();
            }
        }

        var canonical = new StringBuilder();
        part(canonical, "work-cancellation-targets-v1"); part(canonical, employerId);
        part(canonical, schedule.getJobPosting().getId()); part(canonical, schedule.getId());
        part(canonical, schedule.getStatus()); part(canonical, schedule.getTermsVersion());
        part(canonical, schedule.getWorkDate()); part(canonical, schedule.getJobPosting().getTimeZone());
        part(canonical, schedule.getPlannedStartAt()); part(canonical, schedule.getPlannedEndAt());
        part(canonical, schedule.getBreakStartAt()); part(canonical, schedule.getBreakEndAt());
        var entries = new ArrayList<Entry>();
        long confirmed = 0, cancelled = 0, pending = 0;
        for (var app : applications.stream().sorted(Comparator.comparing(JobApplication::getId)).toList()) {
            var assignment = assignmentByApp.get(app.getId());
            var change = assignment == null ? null : changeByAssignment.get(assignment.getId());
            String state = state(app, assignment, change);
            if ("CONFIRMED".equals(state)) confirmed++;
            if ("CANCELLED".equals(state)) cancelled++;
            if ("PENDING".equals(state)) pending++;
            part(canonical, app.getId()); part(canonical, app.getWorkerId()); part(canonical, app.getApplicationRound());
            part(canonical, app.getStatus()); part(canonical, app.getNotSelectedReasonCode());
            part(canonical, assignment == null ? null : assignment.getId()); part(canonical, state);
            if (assignment != null) {
                part(canonical, assignment.getAgreedTimeZone()); part(canonical, assignment.getAgreedStartAt());
                part(canonical, assignment.getAgreedEndAt()); part(canonical, assignment.getCompletedAtUtc());
                part(canonical, assignment.getCompletedBy());
            }
            part(canonical, change == null ? null : change.getId());
            entries.add(new Entry(app, assignment, change, state));
        }
        return new Snapshot(WorkCancellationAllInput.hash(canonical), List.copyOf(entries), confirmed, cancelled, pending);
    }

    private static String state(JobApplication app, WorkAssignment assignment, WorkChange change) {
        if (assignment == null) {
            if ("PENDING".equals(app.getStatus()) || "NOT_SELECTED".equals(app.getStatus())) return app.getStatus();
            throw WorkCancellationAllException.conflict("WORK_STATE_CONFLICT", "지원과 확정 근무 상태를 확인해 주세요.");
        }
        if (!"SELECTED".equals(app.getStatus())) {
            throw WorkCancellationAllException.conflict("WORK_STATE_CONFLICT", "지원과 확정 근무 상태를 확인해 주세요.");
        }
        boolean completed = assignment.getCompletedAtUtc() != null;
        if (completed != (assignment.getCompletedBy() != null) || (completed && change != null)) {
            throw WorkCancellationAllException.unavailable();
        }
        if (completed) return "COMPLETED";
        if (change == null) return "CONFIRMED";
        if (change.getChangeType() == null) throw WorkCancellationAllException.unavailable();
        return change.getChangeType().name();
    }

    private static void part(StringBuilder value, Object part) { WorkCancellationAllInput.part(value, part); }

    public record Entry(JobApplication application, WorkAssignment assignment, WorkChange change, String workStatus) {
        public WorkCancellationAllPreviewResponse.Target view() {
            return new WorkCancellationAllPreviewResponse.Target(application.getId(), application.getWorkerId(),
                application.getApplicationRound(), application.getStatus(),
                assignment == null ? null : assignment.getId(), workStatus);
        }
    }
    public record Snapshot(String version, List<Entry> entries, long confirmedCount, long alreadyCancelledCount, long pendingCount) {}
}
