package com.wonday.farm.change.dto;

import java.time.OffsetDateTime;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.wonday.farm.change.entity.WorkChange;

// 약정은 확정 근무의 복사본, 변경은 최신 원본이다. 과거 공고의 현재 조건으로 대체하지 않는다.
public record WorkChangeResultResponse(
    long assignmentId,
    String agreedTimeZone,
    @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
    OffsetDateTime agreedStartAt,
    @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
    OffsetDateTime agreedEndAt,
    @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
    OffsetDateTime agreedBreakStartAt,
    @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
    OffsetDateTime agreedBreakEndAt,
    long changeId,
    WorkChange.Type changeType,
    WorkChange.Reason reasonCode,
    WorkChange.WeatherReason weatherReasonCode,
    String reasonDetail,
    @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
    OffsetDateTime effectiveAt,
    @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
    OffsetDateTime recordedAt,
    @JsonFormat(shape = JsonFormat.Shape.STRING, without = JsonFormat.Feature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
    OffsetDateTime updatedAt,
    String sourceVersion
) {}
