package com.wonday.farm.job.dto;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.wonday.farm.job.serialization.*;
import com.wonday.farm.job.validation.WorkGroupValidator;

public record UpdateWorkGroupRequest(
    @NotBlank @Pattern(regexp = WorkGroupValidator.PATTERN)
    @JsonDeserialize(using = StrictWorkGroupDeserializer.class) String workGroupId,
    @NotEmpty List<@NotNull @Valid ExpectedSchedule> expectedSchedules) {
    // 모집 취소된 날짜도 포함한 공고 전체 일정의 조회 버전이다.
    public record ExpectedSchedule(
        @NotNull @Positive @JsonDeserialize(using = StrictLongDeserializer.class) Long workScheduleId,
        @NotNull @Positive @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer termsVersion) {}
}
