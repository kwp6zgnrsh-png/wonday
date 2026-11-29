package com.wonday.farm.change.dto;

import java.time.LocalDate;
import java.util.List;
import com.wonday.farm.job.entity.WorkSchedule;

// 현재 회차만 제공한다. 지원 대기자도 명단 확인값과 items에 포함한다.
public record WorkCancellationAllPreviewResponse(
    long jobPostingId, long workScheduleId, LocalDate workDate, WorkSchedule.Status recruitmentStatus,
    String targetsVersion, long confirmedCount, long alreadyCancelledCount, long pendingCount, List<Target> items
) {
    public record Target(long applicationId, long workerId, int applicationRound, String applicationStatus,
        Long assignmentId, String workStatus) {}
}
