package com.wonday.farm.work.dto;

import java.time.LocalDate;
import java.util.List;
import com.wonday.farm.job.entity.WorkSchedule;

public record RecruitmentClosePreviewResponse(long jobPostingId, long workScheduleId, LocalDate workDate,
    WorkSchedule.Status recruitmentStatus, String targetsVersion, long confirmedCount, long pendingCount,
    List<Target> items) {
    public record Target(long applicationId, long workerId, int applicationRound, String applicationStatus,
        Long assignmentId, String workStatus) {}
}
