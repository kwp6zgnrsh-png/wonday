package com.wonday.farm.work.entity;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

// 성공 응답만 보관한다. 자동 만료·삭제·응답 갱신은 하지 않는다.
@Entity
@Table(name = "recruitment_close_receipt")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecruitmentCloseReceipt {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "employer_id", nullable = false, updatable = false)
    private long employerId;
    @Column(name = "request_key", nullable = false, updatable = false, length = 36, columnDefinition = "char(36)")
    private String requestKey;
    @Column(name = "job_posting_id", nullable = false, updatable = false)
    private long jobPostingId;
    @Column(name = "work_schedule_id", nullable = false, updatable = false)
    private long workScheduleId;
    @Column(name = "closure_id", updatable = false)
    private Long closureId;
    @Column(name = "request_fingerprint", nullable = false, updatable = false, length = 64, columnDefinition = "char(64)")
    private String requestFingerprint;
    @Column(name = "response_payload", nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String responsePayload;
    @Column(name = "created_at_utc", nullable = false, updatable = false)
    private LocalDateTime createdAtUtc;

    public RecruitmentCloseReceipt(long employerId, String key, long postingId, long scheduleId, Long closureId,
            String fingerprint, String payload, LocalDateTime nowUtc) {
        this.employerId = employerId; requestKey = key; jobPostingId = postingId; workScheduleId = scheduleId;
        this.closureId = closureId; requestFingerprint = fingerprint; responsePayload = payload; createdAtUtc = nowUtc;
    }
}
