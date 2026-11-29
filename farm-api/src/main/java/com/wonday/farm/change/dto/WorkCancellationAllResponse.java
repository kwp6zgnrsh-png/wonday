package com.wonday.farm.change.dto;

import java.time.OffsetDateTime;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.job.entity.WorkSchedule;

// 성공 당시의 불변 응답으로 보관한다. 이후 사유 보완이나 명단 변경으로 재구성하지 않는다.
public record WorkCancellationAllResponse(long jobPostingId, long workScheduleId,
    WorkSchedule.Status recruitmentStatus, long newlyCancelledCount, long alreadyCancelledCount,
    long notSelectedCount, List<Item> items) {
    public record Item(long assignmentId, long changeId, WorkChange.Type changeType, String sourceVersion,
        @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
        OffsetDateTime effectiveAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
        OffsetDateTime recordedAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
        OffsetDateTime updatedAt) {}
}
