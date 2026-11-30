package com.wonday.farm.change.dto;

import com.wonday.farm.change.serialization.CancellationStringDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

// 고용주·대상 근무·취소 시각은 서버가 결정한다. 조회한 명단 확인값은 그대로 전송한다.
public record WorkCancellationAllRequest(
    @JsonDeserialize(using = CancellationStringDeserializer.class) String expectedTargetsVersion,
    @JsonDeserialize(using = CancellationStringDeserializer.class) String reasonCode,
    @JsonDeserialize(using = CancellationStringDeserializer.class) String weatherReasonCode,
    @JsonDeserialize(using = CancellationStringDeserializer.class) String reasonDetail
) {}
