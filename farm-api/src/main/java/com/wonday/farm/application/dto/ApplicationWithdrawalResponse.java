package com.wonday.farm.application.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record ApplicationWithdrawalResponse(long applicationId, long jobPostingId, long workScheduleId,
        int applicationRound, String status, Instant withdrawnAt) {
    public record Preview(long applicationId, long jobPostingId, long workScheduleId, int applicationRound,
            String title, LocalDate workDate, LocalDateTime plannedStartAt, LocalDateTime plannedEndAt,
            String timeZone, boolean canWithdraw, String unavailableReason, Instant asOf,
            ApplicationWithdrawalResponse receipt) {}
}
