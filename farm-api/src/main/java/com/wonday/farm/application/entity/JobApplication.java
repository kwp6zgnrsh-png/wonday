package com.wonday.farm.application.entity;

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

@Entity
@Table(name = "application")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobApplication {
	@Id @GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@Column(name = "work_schedule_id", nullable = false)
	private long workScheduleId;
	@Column(name = "worker_id", nullable = false)
	private long workerId;
	@Column(nullable = false, length = 32)
	private String status;
	// 미선정 사유는 당시 처리 기준만 저장한다. 기존 행과 과거 회차를 소급 보완하지 않는다.
	@Column(name = "not_selected_reason_code", length = 40)
	private String notSelectedReasonCode;
	// 일반 마감으로 미선정된 지원은 과거 회차가 되어도 해당 마감 이력을 보존한다.
	@Column(name = "recruitment_closure_id")
	private Long recruitmentClosureId;
	// 기존 컬럼의 과거 값은 보존한다. 이번 API의 새 행은 두 접수 시각 모두 UTC다.
	@Column(name = "applied_at", nullable = false)
	private LocalDateTime appliedAt;
	@Column(name = "applied_at_utc")
	private LocalDateTime appliedAtUtc;
	@Column(name = "application_round", nullable = false)
	private int applicationRound;
	// 기존 지원의 접수 당시 버전은 추측하지 않으므로 NULL을 허용한다.
	@Column(name = "applied_terms_version")
	private Integer appliedTermsVersion;
	@Column(name = "is_current", nullable = false)
	private boolean current;

	public JobApplication(long workerId, long scheduleId, int round, int termsVersion, LocalDateTime nowUtc) {
		if (workerId <= 0 || scheduleId <= 0 || round <= 0 || termsVersion <= 0 || nowUtc == null) {
			throw new IllegalArgumentException("Invalid application");
		}
		this.workerId = workerId;
		workScheduleId = scheduleId;
		applicationRound = round;
		appliedTermsVersion = termsVersion;
		appliedAt = nowUtc;
		appliedAtUtc = nowUtc;
		status = "PENDING";
		current = true;
	}


    // 선정만 바꾼다. 최초 지원 버전·시각·회차는 재확인이나 선정으로 덮어쓰지 않는다.
    public void select() {
        if (!current || !"PENDING".equals(status)) throw new IllegalStateException("Application is not pending");
        status = "SELECTED";
    }

	// 날짜 전체 작업 취소의 현재 지원 대기자만 종료한다. 선정·과거 회차는 바꾸지 않는다.
	public void rejectForWorkCancellation() {
		if (!current || !"PENDING".equals(status)) throw new IllegalStateException("Application is not pending");
		status = "NOT_SELECTED";
		notSelectedReasonCode = "WORK_CANCELLED";
	}

	// 일반 모집 마감은 현재 대기 지원만 정리한다. 확정·기존 미선정·과거 회차는 바꾸지 않는다.
	public void rejectForRecruitmentClose(long closureId) {
		if (!current || !"PENDING".equals(status) || closureId <= 0) {
			throw new IllegalStateException("Application is not pending");
		}
		status = "NOT_SELECTED";
		notSelectedReasonCode = "RECRUITMENT_CLOSED";
		recruitmentClosureId = closureId;
	}

	// 구버전 조회의 상태 계약을 유지하며 자발적 지원 취소만 별도 사유로 구분한다.
	public void withdrawByWorker() {
		if (!current || !"PENDING".equals(status)) throw new IllegalStateException("Application is not pending");
		status = "NOT_SELECTED";
		notSelectedReasonCode = "WORKER_WITHDRAWN";
	}

	// 과거 상태·시각·약정 연결은 보존하고 현재 회차 표시만 해제한다.
	public void retireForReapplication() { current = false; }
}
