package com.wonday.farm.work.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "recruitment_close_request_lock")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecruitmentCloseRequestLock {
    @Id @Column(name = "employer_id")
    private long employerId;
}
