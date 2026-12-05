package com.wonday.insurance;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HealthApiTests {
    @Test
    void rootRespondsForTheReleaseHealthCheck() throws Exception {
        MockMvcBuilders.standaloneSetup(new HealthApi()).build().perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(content().string("보험 API 실행 중"));
    }
}