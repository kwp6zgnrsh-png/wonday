package com.wonday.insurance.claim;

import java.time.LocalDateTime;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class ClaimPayoutCompletionService {

	private final ClaimRepository claims;
	private final ClaimHistoryRepository history;
	private final EntityManager entityManager;

	@Transactional(propagation = Propagation.MANDATORY)
	public void complete(long claimCaseId, long assessmentId, String transactionRef, LocalDateTime nowUtc) {
		Objects.requireNonNull(nowUtc, "결과 반영 시각이 필요합니다.");

		ClaimCase claim = claims.lockById(claimCaseId)
			.orElseThrow(() -> new IllegalStateException("지급 결과를 반영할 청구가 없습니다."));

		entityManager.refresh(claim, LockModeType.PESSIMISTIC_WRITE);

		if ("PAID".equals(claim.getStatus())) {
			return;
		}

		if (!ClaimCase.APPROVED.equals(claim.getStatus())) {
			throw new IllegalStateException("최종 승인된 청구만 지급 완료로 변경할 수 있습니다.");
		}

		claim.reviewTransition(ClaimCase.APPROVED, "PAID", nowUtc);

		ClaimHistory entry = ClaimHistory.paymentCompleted(claimCaseId, assessmentId, transactionRef,
			claim.getUpdatedAt());

		history.saveAndFlush(entry);
	}
}