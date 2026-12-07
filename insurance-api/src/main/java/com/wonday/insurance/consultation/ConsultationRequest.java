package com.wonday.insurance.consultation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record ConsultationRequest(@NotBlank @Size(max = 2000) String message,
        @Size(max = 8) List<@NotNull @Valid Turn> history) {
    public ConsultationRequest {
        history = history == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(history));
    }
    public enum Role { USER, ASSISTANT }
    public record Turn(@NotNull Role role, @NotBlank @Size(max = 2000) String content) {
        @Override public String toString() { return "Turn[REDACTED]"; }
    }
    @Override public String toString() { return "ConsultationRequest[REDACTED]"; }
}
