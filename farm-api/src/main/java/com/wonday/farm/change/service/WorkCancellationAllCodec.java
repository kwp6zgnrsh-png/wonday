package com.wonday.farm.change.service;

import com.wonday.farm.change.dto.WorkCancellationAllResponse;
import org.springframework.stereotype.Component;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

// 성공 당시 응답을 보관하며 시간대 오프셋과 마이크로초를 유지한다.
@Component
public class WorkCancellationAllCodec {
    private final JsonMapper mapper = JsonMapper.builder()
        .disable(DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
        .disable(DateTimeFeature.WRITE_DATES_WITH_CONTEXT_TIME_ZONE)
        .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    public String encode(WorkCancellationAllResponse response) { return mapper.writeValueAsString(response); }
    public WorkCancellationAllResponse decode(String payload) { return mapper.readValue(payload, WorkCancellationAllResponse.class); }
}
