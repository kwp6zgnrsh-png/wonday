package com.wonday.insurance.claim;

import java.time.OffsetDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.payout.InsurancePayoutExecutionService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
@Slf4j
class AdminClaimApprovalService {

	private final AdminClaimReviewService review;
	private final InsurancePayoutExecutionService payouts;

	@Transactional(propagation = Propagation.NEVER)
	public void approve(long adminId, String rawClaimId, String reason, OffsetDateTime expectedUpdatedAt,
		long assessmentId, long payoutBandId, long expectedAmount, String expectedRuleVersion) {
		long claimCaseId = AdminClaimQueryService.id(rawClaimId);

		// 별도 빈의 트랜잭션이므로 이 호출이 정상 반환되면
		// 승인 근거·지급 대기 건·승인 이력이 커밋된 상태다.
		review.approve(adminId, rawClaimId, reason, expectedUpdatedAt, assessmentId, payoutBandId, expectedAmount,
			expectedRuleVersion);

		try {
			// 승인 트랜잭션 밖에서 지급을 시작한다.
			payouts.executeApproved(claimCaseId);
		} catch (RuntimeException exception) {
			// 승인은 이미 커밋됐다.
			// 지급 준비나 결과 저장 실패를 승인 실패로 응답하지 않는다.
			// 저장된 READY 또는 CONFIRMING 건은 후속 복구 대상이다.
			log.error("최종 승인 후 보험금 지급 실행을 완료하지 못했습니다. " + "claimCaseId={}, exceptionType={}", claimCaseId,
				exception.getClass().getSimpleName());
		}
	}
}