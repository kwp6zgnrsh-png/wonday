package com.wonday.farm.work.dto;

import com.wonday.farm.work.serialization.RecruitmentCloseStringDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

public record RecruitmentCloseRequest(
    @JsonDeserialize(using = RecruitmentCloseStringDeserializer.class) String expectedTargetsVersion
) {}
