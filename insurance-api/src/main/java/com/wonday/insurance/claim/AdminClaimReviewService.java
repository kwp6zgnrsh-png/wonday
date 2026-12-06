package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.payout.InsurancePayoutCreationService;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
@RequiredArgsConstructor
class AdminClaimReviewService {
	private final MemberAccessService members;
	private final AdminClaimRepository visibleClaims;
	private final ClaimRepository claims;
	private final ClaimHistoryRepository history;
	private final Clock clock;
	private final ClaimApprovalPolicy approval;
	private final InsurancePayoutCreationService payoutCreation;

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void approve(long adminId, String rawId, String reason, OffsetDateTime expectedUpdatedAt,
			long assessmentId, long payoutBandId, long expectedAmount, String expectedRuleVersion) {
		members.lockAdmin(adminId);
		long id = AdminClaimQueryService.id(rawId);
		// Different claims under one annual contract must share the same payout reservation lock.
		approval.lockContract(id);
		var claim = claims.lockById(id).orElseThrow(AdminClaimQueryException::notFound);
		visibleClaims.visibleId(id).orElseThrow(AdminClaimQueryException::notFound);
		if (!claim.getUpdatedAt().equals(expectedUpdatedAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()))
			throw new AdminClaimQueryException(HttpStatus.CONFLICT, "CLAIM_STATE_CHANGED", "Claim has changed; reload the claim");
		var decision = approval.evaluate(id, true);
		if (!decision.ready()) throw new AdminClaimQueryException(HttpStatus.CONFLICT, decision.blockedReason(), "Approval prerequisites are not ready");
		if (decision.assessmentId()!=assessmentId || decision.payoutBandId()!=payoutBandId || decision.amount()!=expectedAmount
				|| !decision.ruleVersion().equals(expectedRuleVersion))
			throw new AdminClaimQueryException(HttpStatus.CONFLICT, "APPROVAL_RESULT_CHANGED", "Score or payout table has changed; reload the claim");
		var now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		claim.reviewTransition(ClaimCase.REVIEWING, ClaimCase.APPROVED, now);
		approval.save(id, adminId, decision, reason, claim.getUpdatedAt());
		// 승인 근거와 지급 대기 건을 같은 트랜잭션에서 저장한다.
		payoutCreation.createForApprovedClaim(id);
		var entry = new ClaimHistory(id, adminId, "APPROVE", ClaimCase.REVIEWING, ClaimCase.APPROVED, reason.strip(), claim.getUpdatedAt());
		entry.useAssessment(assessmentId);
		history.saveAndFlush(entry);
	}

	@Transactional
	public void hold(long adminId, String rawId, String reason, OffsetDateTime expectedUpdatedAt) {
		transition(adminId, rawId, reason, expectedUpdatedAt, "HOLD", ClaimCase.REVIEWING, ClaimCase.ON_HOLD);
	}

	@Transactional
	public void resume(long adminId, String rawId, String reason, OffsetDateTime expectedUpdatedAt) {
		transition(adminId, rawId, reason, expectedUpdatedAt, "RESUME", ClaimCase.ON_HOLD, ClaimCase.REVIEWING);
	}

	private void transition(long adminId, String rawId, String reason, OffsetDateTime expectedUpdatedAt,
			String action, String from, String to) {
		members.lockAdmin(adminId);
		long id = AdminClaimQueryService.id(rawId);
		var claim = claims.lockById(id).orElseThrow(AdminClaimQueryException::notFound);
		visibleClaims.visibleId(id).orElseThrow(AdminClaimQueryException::notFound);
		if (expectedUpdatedAt == null || !claim.getUpdatedAt().equals(expectedUpdatedAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()))
			throw new AdminClaimQueryException(HttpStatus.CONFLICT, "CLAIM_STATE_CHANGED", "Claim has changed; reload the claim");
		var now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		claim.reviewTransition(from, to, now);
		history.saveAndFlush(new ClaimHistory(id, adminId, action, from, to, reason.strip(), claim.getUpdatedAt()));
	}
}
