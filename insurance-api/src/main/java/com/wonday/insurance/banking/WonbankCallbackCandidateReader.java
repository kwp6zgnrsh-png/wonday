package com.wonday.insurance.banking;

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
class WonbankCallbackCandidateReader {

	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	public List<Long> findCandidates(int limit) {
		if (limit < 1 || limit > 1000) {
			throw new IllegalArgumentException("콜백 배치 조회 개수는 1~1000이어야 합니다.");
		}

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		return entityManager.createQuery("""
				select inbox.id
				from WonbankCallbackInbox inbox
				where inbox.status = :status
				  and inbox.nextAttemptAt <= :now
				order by inbox.nextAttemptAt, inbox.id
				""", Long.class)
			.setParameter("status", WonbankCallbackInbox.Status.PENDING)
			.setParameter("now", now)
			.setMaxResults(limit)
			.getResultList();
	}
}