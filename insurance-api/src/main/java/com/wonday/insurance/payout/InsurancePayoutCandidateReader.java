package com.wonday.insurance.payout;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class InsurancePayoutCandidateReader {

	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	public List<Long> findCandidates(int limit) {
		if (limit < 1 || limit > 1000) {
			throw new IllegalArgumentException("지급 배치 조회 개수는 1~1000이어야 합니다.");
		}

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		return entityManager.createQuery("""
				select payout.claimCaseId
				from InsurancePayout payout, ClaimCase claim
				where claim.id = payout.claimCaseId
				  and claim.status = 'APPROVED'
				  and (
				      payout.status = :ready
				      or (
				          payout.status = :confirming
				          and (
				              payout.leaseUntil is null
				              or payout.leaseUntil <= :now
				          )
				      )
				  )
				  and (
				      payout.nextAttemptAt is null
				      or payout.nextAttemptAt <= :now
				  )
				order by
				    coalesce(
				        payout.nextAttemptAt,
				        payout.requestedAt,
				        :oldest
				    ),
				    payout.id
				""", Long.class)
			.setParameter("ready", InsurancePayout.Status.READY)
			.setParameter("confirming", InsurancePayout.Status.CONFIRMING)
			.setParameter("now", now)
			.setParameter("oldest", LocalDateTime.of(1000, 1, 1, 0, 0))
			.setMaxResults(limit)
			.getResultList();
	}
}