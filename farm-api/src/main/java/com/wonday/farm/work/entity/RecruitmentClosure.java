package com.wonday.farm.work.entity;

import java.time.LocalDateTime;
import com.wonday.farm.job.entity.WorkSchedule;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

// 실제 OPEN·PAUSED → CLOSED 전환 한 번의 이력이다. 재개 후 재마감은 새 행을 만든다.
@Entity
@Table(name = "recruitment_closure")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecruitmentClosure {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "employer_id", nullable = false, updatable = false)
    private long employerId;
    @Column(name = "job_posting_id", nullable = false, updatable = false)
    private long jobPostingId;
    @Column(name = "work_schedule_id", nullable = false, updatable = false)
    private long workScheduleId;
    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status", nullable = false, updatable = false, length = 32)
    private WorkSchedule.Status previousStatus;
    @Column(name = "closed_at_utc", nullable = false, updatable = false)
    private LocalDateTime closedAtUtc;
    @Column(name = "confirmed_count", nullable = false, updatable = false)
    private long confirmedCount;
    @Column(name = "not_selected_count", nullable = false, updatable = false)
    private long notSelectedCount;

    public RecruitmentClosure(long employerId, long postingId, long scheduleId, WorkSchedule.Status previousStatus,
            LocalDateTime nowUtc, long confirmedCount, long notSelectedCount) {
        if (employerId <= 0 || postingId <= 0 || scheduleId <= 0 || nowUtc == null
                || (previousStatus != WorkSchedule.Status.OPEN && previousStatus != WorkSchedule.Status.PAUSED)
                || confirmedCount < 0 || notSelectedCount < 0) throw new IllegalArgumentException("Invalid closure");
        this.employerId = employerId; jobPostingId = postingId; workScheduleId = scheduleId;
        this.previousStatus = previousStatus; closedAtUtc = nowUtc;
        this.confirmedCount = confirmedCount; this.notSelectedCount = notSelectedCount;
    }
}
