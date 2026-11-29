package com.wonday.farm.change.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

// 성공 기록이 없는 첫 요청도 고용주별로 직렬화한다.
@Entity
@Table(name = "work_cancellation_request_lock")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkCancellationRequestLock {
    @Id @Column(name = "employer_id")
    private Long employerId;
}
