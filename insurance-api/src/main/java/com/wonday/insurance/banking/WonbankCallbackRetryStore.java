package com.wonday.insurance.banking;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankCallbackRetryStore {

	private final WonbankCallbackInboxRepository inboxes;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void defer(long inboxId) {
		Optional<WonbankCallbackInbox> found = inboxes.findForUpdateById(inboxId);

		if (found.isEmpty()) {
			return;
		}

		WonbankCallbackInbox inbox = found.orElseThrow();

		entityManager.refresh(inbox, LockModeType.PESSIMISTIC_WRITE);

		if (inbox.getStatus() == WonbankCallbackInbox.Status.PROCESSED) {
			return;
		}

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		// 다른 작업자가 이미 재예약했다면 시각과 횟수를 다시 변경하지 않는다.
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