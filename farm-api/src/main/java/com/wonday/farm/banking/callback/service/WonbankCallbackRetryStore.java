package com.wonday.farm.banking.callback.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox.Status;
import com.wonday.farm.banking.callback.repository.WonbankCallbackInboxRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
public class WonbankCallbackRetryStore {

	private final WonbankCallbackInboxRepository inboxes;
	private final EntityManager entityManager;
	private final Clock clock;

	public WonbankCallbackRetryStore(WonbankCallbackInboxRepository inboxes, EntityManager entityManager,
		@Qualifier("farmWonbankClock") Clock clock) {
		this.inboxes = inboxes;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public void defer(long inboxId) {
		if (inboxId <= 0) {
			throw new IllegalArgumentException("콜백 수신 기록 ID는 양수여야 합니다.");
		}

		Optional<WonbankCallbackInbox> found = inboxes.findByIdForUpdate(inboxId);

		if (found.isEmpty()) {
			return;
		}

		WonbankCallbackInbox inbox = found.orElseThrow();

		entityManager.refresh(inbox, LockModeType.PESSIMISTIC_WRITE);

		if (inbox.getStatus() == Status.PROCESSED) {
			return;
		}

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);

		// 다른 작업자가 이미 재예약했다면 횟수를 중복 증가시키지 않는다.
		if (now.isBefore(inbox.getNextAttemptAt())) {
			return;
		}

		long delaySeconds = retryDelay(inbox.getAttemptCount());

		inbox.defer("CALLBACK_PROCESSING_FAILED", now.plusSeconds(delaySeconds), now);

		inboxes.flush();
	}

	private long retryDelay(long attemptCount) {
		long delay = 30L;
		long steps = Math.min(attemptCount, 4L);

		for (long index = 0; index < steps; index++) {
			delay = Math.min(delay * 2L, 300L);
		}

		return delay;
	}
}