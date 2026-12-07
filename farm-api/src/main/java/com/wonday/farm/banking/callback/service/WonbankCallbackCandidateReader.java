package com.wonday.farm.banking.callback.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox.Status;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@Component
public class WonbankCallbackCandidateReader {

	private final EntityManager entityManager;
	private final Clock clock;

	public WonbankCallbackCandidateReader(EntityManager entityManager, @Qualifier("farmWonbankClock") Clock clock) {
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	public List<Long> findCandidates(int limit) {
		if (limit <= 0 || limit > 100) {
			throw new IllegalArgumentException("콜백 배치 조회 건수는 1~100이어야 합니다.");
		}

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);

		return entityManager.createQuery("""
				select inbox.id
				from WonbankCallbackInbox inbox
				where inbox.status = :status
				  and inbox.nextAttemptAt <= :now
				order by inbox.nextAttemptAt, inbox.id
				""", Long.class)
			.setParameter("status", Status.PENDING)
			.setParameter("now", now)
			.setMaxResults(limit)
			.getResultList();
	}
}