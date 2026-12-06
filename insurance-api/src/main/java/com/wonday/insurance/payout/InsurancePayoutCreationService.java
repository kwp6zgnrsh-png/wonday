package com.wonday.insurance.payout;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class InsurancePayoutCreationService {

	private final InsurancePayoutRepository payouts;
	private final EntityManager entityManager;

	@Transactional(propagation = Propagation.MANDATORY)
	public long createForApprovedClaim(long claimCaseId) {
		if (claimCaseId <= 0) {
			throw new IllegalArgumentException("유효한 보험금 청구 ID가 필요합니다.");
		}

		List<Object> claims = entityManager.createQuery("""
				select claim
				from ClaimCase claim
				where claim.id = :claimCaseId
				""", Object.class)
			.setParameter("claimCaseId", claimCaseId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (claims.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "보험금 청구를 찾을 수 없습니다.");
		}

		// 최신 점수나 지급표를 재계산하지 않고 저장된 승인 근거를 읽는다.
		List<Object[]> approvals = entityManager.createQuery("""
			select approval.assessmentId,
			       approval.amount,
			       claim.status
			from ClaimPayoutApproval approval, ClaimCase claim
			where approval.claimCaseId = claim.id
			  and claim.id = :claimCaseId
			""", Object[].class).setParameter("claimCaseId", claimCaseId).getResultList();

		if (approvals.isEmpty()) {
			throw conflict("지급에 필요한 승인 근거가 없습니다.");
		}

		Object[] source = approvals.getFirst();

		long assessmentId = ((Number)source[0]).longValue();
		long amount = ((Number)source[1]).longValue();
		String claimStatus = (String)source[2];

		if (!"APPROVED".equals(claimStatus) && !"PAID".equals(claimStatus)) {
			throw conflict("승인된 청구만 지급 건을 생성할 수 있습니다.");
		}

		Optional<InsurancePayout> existing = payouts.findForUpdateByClaimCaseId(claimCaseId);

		if (existing.isPresent()) {
			InsurancePayout payout = existing.get();

			entityManager.refresh(payout, LockModeType.PESSIMISTIC_WRITE);

			if (payout.getApprovedAssessmentId() != assessmentId || payout.getAmount() != amount) {
				throw conflict("기존 지급 건과 저장된 승인 근거가 일치하지 않습니다.");
			}

			return Objects.requireNonNull(payout.getId());
		}

		if ("PAID".equals(claimStatus)) {
			throw conflict("지급 완료 청구의 지급 기록을 확인해야 합니다.");
		}

		InsurancePayout payout = InsurancePayout.create(claimCaseId, assessmentId, amount);

		return Objects.requireNonNull(payouts.saveAndFlush(payout).getId());
	}

	private ResponseStatusException conflict(String message) {
		return new ResponseStatusException(HttpStatus.CONFLICT, message);
	}
}