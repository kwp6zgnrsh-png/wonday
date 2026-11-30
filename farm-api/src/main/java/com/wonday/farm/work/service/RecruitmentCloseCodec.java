package com.wonday.farm.work.service;

import com.wonday.farm.work.dto.RecruitmentCloseResponse;
import org.springframework.stereotype.Component;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
public class RecruitmentCloseCodec {
    private final JsonMapper mapper = JsonMapper.builder()
        .disable(DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
        .disable(DateTimeFeature.WRITE_DATES_WITH_CONTEXT_TIME_ZONE)
        .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS).build();
    public String encode(RecruitmentCloseResponse response) { return mapper.writeValueAsString(response); }
    public RecruitmentCloseResponse decode(String payload) { return mapper.readValue(payload, RecruitmentCloseResponse.class); }
}
