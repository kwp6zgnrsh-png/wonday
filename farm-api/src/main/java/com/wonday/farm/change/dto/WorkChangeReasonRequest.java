package com.wonday.farm.change.dto;

import com.wonday.farm.change.serialization.WorkChangeReasonStringDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

// 전체 교체 요청이다. reasonDetail 생략·null·공백은 기존 설명 삭제를 의미한다.
// sourceVersion은 보험 변경 버전과 같은 문자열이며 일정 termsVersion과 구분한다.
public record WorkChangeReasonRequest(
    @JsonDeserialize(using = WorkChangeReasonStringDeserializer.class) String expectedSourceVersion,
    @JsonDeserialize(using = WorkChangeReasonStringDeserializer.class) String reasonCode,
    @JsonDeserialize(using = WorkChangeReasonStringDeserializer.class) String weatherReasonCode,
    @JsonDeserialize(using = WorkChangeReasonStringDeserializer.class) String reasonDetail
) {}
