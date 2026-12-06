package com.wonday.farm.job.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import com.wonday.farm.job.entity.WorkSchedule;

// 기존 필드는 유지하고, 집계는 조회 범위 안의 근로자 중복을 제거한 인원이다.
public record MyJobPostingsResponse(List<Posting> jobPostings, Summary summary, OffsetDateTime asOf) {
    public MyJobPostingsResponse(List<Posting> jobPostings) {
        this(jobPostings, new Summary(jobPostings.size(), 0, 0, 0), null);
    }
    public record Summary(long postingCount, long recruitingPostingCount, long applicantCount, long pendingCount) {}
    public record Posting(long jobPostingId, String title, String description, String cropCode, String workTypeCode,
        String workLocation, String timeZone, int headcount, long dailyWage, List<Schedule> schedules,
        BigDecimal latitude, BigDecimal longitude, String workGroupId,
        String cropName, String workTypeName, long applicantCount, long pendingCount, boolean recruiting, String provinceCode, String districtCode) {}
    public record Schedule(long workScheduleId, LocalDate workDate, LocalDateTime plannedStartAt,
        LocalDateTime plannedEndAt, LocalDateTime breakStartAt, LocalDateTime breakEndAt,
        WorkSchedule.Status status, int termsVersion, long applicantCount, long confirmedCount,
        long remainingSlots, long pendingCount, boolean recruiting) {}
}
