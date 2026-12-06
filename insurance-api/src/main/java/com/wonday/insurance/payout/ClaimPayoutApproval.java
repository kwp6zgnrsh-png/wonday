package com.wonday.insurance.payout;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "claim_approval")
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class ClaimPayoutApproval {

	@Id
	@Column(name = "claim_case_id")
	private Long claimCaseId;

	@Column(name = "assessment_id", nullable = false)
	private long assessmentId;

	@Column(name = "amount_krw", nullable = false)
	private long amount;
}