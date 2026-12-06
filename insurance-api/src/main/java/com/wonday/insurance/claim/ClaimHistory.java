package com.wonday.insurance.claim;

import jakarta.persistence.*;

import java.time.LocalDateTime;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "claim_history")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class ClaimHistory {
	static final String REJECT = "REJECT";

	void useAssessment(long id) {
		this.assessmentId = id;
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "claim_case_id", nullable = false)
	private long claimCaseId;

	@Column(name = "assessment_id")
	private Long assessmentId;

	@Column(name = "actor_id")
	private Long actorId;

	@Column(nullable = false, length = 48)
	private String action;

	@Column(name = "from_status", length = 40)
	private String fromStatus;

	@Column(name = "to_status", nullable = false, length = 40)
	private String toStatus;

	@Column(columnDefinition = "TEXT")
	@Getter
	private String reason;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	ClaimHistory(long claimCaseId, LocalDateTime now) {
		this.claimCaseId = claimCaseId;
		this.action = "AUTO_RECEIVED";
		this.toStatus = ClaimCase.REVIEWING;
		this.reason = "기상 사유의 근무 전날·당일 시작 전 취소 자동 접수";
		this.createdAt = now;
	}

	ClaimHistory(long claimCaseId, long adminId, String reason, LocalDateTime now) {
		this.claimCaseId = claimCaseId;
		this.actorId = adminId;
		this.action = REJECT;
		this.fromStatus = ClaimCase.REVIEWING;
		this.toStatus = ClaimCase.REJECTED;
		this.reason = reason;
		this.createdAt = now;
	}

	ClaimHistory(long claimCaseId, long adminId, String action, String fromStatus, String toStatus, String reason,
		LocalDateTime now) {
		this.claimCaseId = claimCaseId;
		this.actorId = adminId;
		this.action = action;
		this.fromStatus = fromStatus;
		this.toStatus = toStatus;
		this.reason = reason;
		this.createdAt = now;
	}

	/* kwp6zgnrsh */
	static ClaimHistory paymentCompleted(long claimCaseId, long assessmentId, String transactionRef,
		LocalDateTime nowUtc) {
		ClaimHistory entry = new ClaimHistory();

		entry.claimCaseId = claimCaseId;
		entry.assessmentId = assessmentId;

		// 직원의 승인 이후 서버가 확인한 지급 완료 이력이다.
		entry.actorId = null;
		entry.action = "PAYMENT_COMPLETED";
		entry.fromStatus = ClaimCase.APPROVED;
		entry.toStatus = "PAID";
		entry.reason = "원뱅킹 지급 완료: " + transactionRef;
		entry.createdAt = nowUtc;

		return entry;
	}
}
