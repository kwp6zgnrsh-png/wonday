package com.wonday.insurance;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Stable readiness response used by the production release health check. */
@RestController
public class HealthApi {

    @GetMapping(value = "/", produces = "text/plain;charset=UTF-8")
    public String readiness() {
        return "보험 API 실행 중";
    }
}