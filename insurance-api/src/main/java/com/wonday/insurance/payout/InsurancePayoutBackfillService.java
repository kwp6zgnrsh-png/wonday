package com.wonday.insurance.payout;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class InsurancePayoutBackfillService {

	private final InsurancePayoutRepository payouts;
	private final InsurancePayoutCreationService creation;
	private final EntityManager entityManager;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public long backfillConfirmedUnpaidClaim(long claimCaseId) {
		if (claimCaseId <= 0) {
			throw new IllegalArgumentException("유효한 청구 ID가 필요합니다.");
		}

		// 기존 승인·지급 생성 경로와 같은 청구 잠금을 사용한다.
		List<Object> claims = entityManager.createQuery("""
				select claim
				from ClaimCase claim
				where claim.id = :claimCaseId
				""", Object.class)
			.setParameter("claimCaseId", claimCaseId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (claims.size() != 1) {
			throw new IllegalStateException("이관 대상 청구가 없습니다.");
		}

		Optional<InsurancePayout> existing = payouts.findForUpdateByClaimCaseId(claimCaseId);

		if (existing.isPresent()) {
			// 이미 생성된 지급은 상태·요청·성공 결과를 변경하지 않는다.
			return Objects.requireNonNull(existing.orElseThrow().getId());
		}

		// 잠금 이후 현재 상태를 값 조회로 다시 확인한다.
		String status = entityManager.createQuery("""
			select claim.status
			from ClaimCase claim
			where claim.id = :claimCaseId
			""", String.class).setParameter("claimCaseId", claimCaseId).getSingleResult();

		if (!"APPROVED".equals(status)) {
			throw new IllegalStateException("지급 행이 없는 최종 승인 청구만 이관할 수 있습니다.");
		}

		Long completedHistoryCount = entityManager.createQuery("""
			select count(history)
			from ClaimHistory history
			where history.claimCaseId = :claimCaseId
			  and (
			      history.action = 'PAYMENT_COMPLETED'
			      or history.toStatus = 'PAID'
			  )
			""", Long.class).setParameter("claimCaseId", claimCaseId).getSingleResult();

		if (completedHistoryCount.longValue() != 0L) {
			throw new IllegalStateException("지급 완료 이력이 있습니다. 실제 거래를 먼저 대조해야 합니다.");
		}

		// 최신 평가나 지급표를 재계산하지 않는다.
		// 기존 생성 서비스가 claim_approval의 평가 ID와 금액을 사용한다.
		return creation.createForApprovedClaim(claimCaseId);
	}
}