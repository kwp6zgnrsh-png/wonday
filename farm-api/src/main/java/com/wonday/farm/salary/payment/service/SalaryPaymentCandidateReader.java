package com.wonday.farm.salary.payment.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.salary.payment.entity.SalaryPayment.Status;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@Component
public class SalaryPaymentCandidateReader {

	private final EntityManager entityManager;
	private final Clock clock;

	public SalaryPaymentCandidateReader(EntityManager entityManager, @Qualifier("farmWonbankClock") Clock clock) {
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	public List<Long> findCandidates(int limit) {
		if (limit <= 0 || limit > 100) {
			throw new IllegalArgumentException("급여 배치 조회 건수는 1~100이어야 합니다.");
		}

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);

		return entityManager.createQuery("""
				select payment.workAssignmentId
				from SalaryPayment payment
				where payment.status in :statuses
				  and (
				      payment.nextAttemptAt is null
				      or payment.nextAttemptAt <= :now
				  )
				  and (
				      payment.leaseUntil is null
				      or payment.leaseUntil <= :now
				  )
				order by coalesce(payment.nextAttemptAt, payment.createdAt),
				         payment.id
				""", Long.class)
			.setParameter("statuses", List.of(Status.READY, Status.CONFIRMING))
			.setParameter("now", now)
			.setMaxResults(limit)
			.getResultList();
	}
}