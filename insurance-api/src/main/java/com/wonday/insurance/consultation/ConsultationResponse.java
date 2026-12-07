package com.wonday.insurance.consultation;

import java.time.OffsetDateTime;
import java.util.List;

public record ConsultationResponse(String answer, List<Evidence> evidence, List<ToolUse> toolsUsed,
        OffsetDateTime answeredAt) {
    public record Evidence(String kind, Long claimId, Object facts) {
        @Override public String toString() { return "Evidence[REDACTED]"; }
    }
    public record ToolUse(String name, Long claimId, String outcome) {}
    @Override public String toString() { return "ConsultationResponse[REDACTED]"; }
}
