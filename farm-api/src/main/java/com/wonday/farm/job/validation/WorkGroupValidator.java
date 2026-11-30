package com.wonday.farm.job.validation;

import java.util.Set;
import com.wonday.farm.job.exception.JobPostingException;

// 외부 코드로 추론하지 않고 고용주가 선택한 작업군만 저장한다.
public final class WorkGroupValidator {
    public static final String PATTERN = "OPEN_FIELD_HARVEST|OPEN_FIELD_TRANSPLANTING|OPEN_FIELD_PESTICIDE_SPRAYING|FACILITY_HARVEST|FACILITY_TRANSPLANTING|FACILITY_PESTICIDE_SPRAYING";
    public static final Set<String> VALUES = Set.of("OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING",
        "OPEN_FIELD_PESTICIDE_SPRAYING", "FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING");
    private WorkGroupValidator() {}
    public static void require(String value) {
        if (value == null || !VALUES.contains(value))
            throw new JobPostingException("INVALID_WORK_GROUP", "허용된 작업군을 선택해 주세요.", "workGroupId");
    }
}
