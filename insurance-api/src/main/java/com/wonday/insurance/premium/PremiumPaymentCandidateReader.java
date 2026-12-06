package com.wonday.insurance.premium;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class PremiumPaymentCandidateReader {

	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public List<PremiumPaymentCandidate> findAutomaticPayments(int limit) {
		validateLimit(limit);

		LocalDateTime now = nowUtc();

		return entityManager.createQuery("""
				select new com.wonday.insurance.premium.PremiumPaymentCandidate(
					contract.memberId,
					bill.contractId,
					bill.installmentNumber
				)
				from PremiumBill bill,
				     InsuranceContract contract,
				     PremiumAutoPayment setting
				where contract.id = bill.contractId
				     and setting.contractId = contract.id
				     and setting.enabled = true
				     and setting.enabledAt is not null
				     and bill.dueAt >= setting.enabledAt
				     and contract.status = 'ACTIVE'
				     and contract.coverageTo > :now
				     and contract.termsAccepted = true
				     and bill.status = :status
				     and bill.dueAt <= :now
				     and (
				       bill.nextAttemptAt is null
				       or bill.nextAttemptAt <= :now
				     )
				order by coalesce(bill.nextAttemptAt, bill.dueAt), bill.id
				""", PremiumPaymentCandidate.class)
			.setParameter("status", PremiumBill.Status.READY)
			.setParameter("now", now)
			.setMaxResults(limit)
			.getResultList();
	}

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public List<PremiumPaymentCandidate> findConfirmations(int limit) {
		validateLimit(limit);

		LocalDateTime now = nowUtc();

		return entityManager.createQuery("""
				select new com.wonday.insurance.premium.PremiumPaymentCandidate(
					contract.memberId,
					bill.contractId,
					bill.installmentNumber
				)
				from PremiumBill bill, InsuranceContract contract
				where contract.id = bill.contractId
				  and bill.status = :status
				  and (
					bill.nextAttemptAt is null
					or bill.nextAttemptAt <= :now
				  )
				  and (
					bill.leaseUntil is null
					or bill.leaseUntil <= :now
				  )
				order by coalesce(
					bill.nextAttemptAt,
					bill.leaseUntil,
					bill.requestedAt
				), bill.id
				""", PremiumPaymentCandidate.class)
			.setParameter("status", PremiumBill.Status.CONFIRMING)
			.setParameter("now", now)
			.setMaxResults(limit)
			.getResultList();
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private void validateLimit(int limit) {
		if (limit < 1 || limit > 1000) {
			throw new IllegalArgumentException("보험료 처리 후보 조회 개수는 1부터 1000까지여야 합니다.");
		}
	}
}