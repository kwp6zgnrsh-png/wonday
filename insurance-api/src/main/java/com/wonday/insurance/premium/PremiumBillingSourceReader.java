package com.wonday.insurance.premium;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class PremiumBillingSourceReader {

	private final EntityManager entityManager;
	private final MemberAccessService members;

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public PremiumBillingSource read(long memberId, long contractId) {
		members.requireWorker(memberId);

		if (contractId <= 0) {
			throw new PremiumBillingException(HttpStatus.BAD_REQUEST, "INVALID_CONTRACT_ID", "보험 계약 ID를 확인해 주세요.");
		}

		List<PremiumBillingSource> sources = entityManager.createQuery("""
				select new com.wonday.insurance.premium.PremiumBillingSource(
					contract.id,
					contract.memberId,
					contract.productVersionId,
					contract.termsAccepted,
					contract.acceptedAt,
					contract.status,
					productVersion.premiumTerms
				)
				from InsuranceContract contract, ProductVersion productVersion
				where contract.id = :contractId
				  and contract.memberId = :memberId
				  and productVersion.id = contract.productVersionId
				""", PremiumBillingSource.class)
			.setParameter("contractId", contractId)
			.setParameter("memberId", memberId)
			.getResultList();

		if (sources.isEmpty()) {
			throw new PremiumBillingException(HttpStatus.NOT_FOUND, "CONTRACT_NOT_FOUND", "본인의 보험 계약을 찾을 수 없습니다.");
		}

		return sources.getFirst();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public boolean isBeforeCoverageEnd(long memberId, long contractId, LocalDateTime nowUtc) {
		Long count = entityManager.createQuery("""
				select count(contract)
				from InsuranceContract contract
				where contract.id = :contractId
				  and contract.memberId = :memberId
				  and contract.coverageTo > :now
				""", Long.class)
			.setParameter("contractId", contractId)
			.setParameter("memberId", memberId)
			.setParameter("now", nowUtc)
			.getSingleResult();

		return count != null && count == 1L;
	}
}