package com.wonday.farm.work.dto;

import java.time.OffsetDateTime;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.wonday.farm.job.entity.WorkSchedule;

// 현재 조회 결과가 아니라 성공 요청 당시의 응답으로 보관한다.
public record RecruitmentCloseResponse(long jobPostingId, long workScheduleId,
    WorkSchedule.Status recruitmentStatus, Long closureId,
    @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
    OffsetDateTime closedAt, long confirmedCount, long notSelectedCount) {}
