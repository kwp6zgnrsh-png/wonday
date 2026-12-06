package com.wonday.insurance.support;

import java.util.Map;
import tools.jackson.databind.ObjectMapper;

/** Shared JSON login body for existing MVC integration fixtures. */
public final class InsuranceAuthClient {
    private static final ObjectMapper JSON = new ObjectMapper();
    private InsuranceAuthClient() {}
    public static String jsonCredentials(String loginId, String password) {
        return JSON.writeValueAsString(Map.of("loginId", loginId, "password", password));
    }
}
