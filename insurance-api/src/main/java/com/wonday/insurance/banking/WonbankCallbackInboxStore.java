package com.wonday.insurance.banking;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankCallbackInboxStore {

	private final WonbankCallbackInboxRepository inboxes;
	private final WonbankCallbackJson json;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public void receive(WonbankTransactionSucceededEvent event) {
		String fingerprint = json.fingerprint(event);

		Optional<WonbankCallbackInbox> existing = inboxes.findLockedByEventRef(event.eventRef());

		if (existing.isPresent()) {
			requireSameEvent(existing.orElseThrow(), fingerprint);

			return;
		}

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		WonbankCallbackInbox inbox = WonbankCallbackInbox.received(event.eventRef(), event.transactionRef(),
			event.transactionType(), event.businessReference(), json.encode(event), fingerprint, nowUtc);

		// 동시 삽입 충돌도 이 트랜잭션 안에서 발생하도록 flush한다.
		inboxes.saveAndFlush(inbox);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean confirmExisting(WonbankTransactionSucceededEvent event) {
		Optional<WonbankCallbackInbox> existing = inboxes.findLockedByEventRef(event.eventRef());

		if (existing.isEmpty()) {
			return false;
		}

		requireSameEvent(existing.orElseThrow(), json.fingerprint(event));

		return true;
	}

	private void requireSameEvent(WonbankCallbackInbox existing, String fingerprint) {
		entityManager.refresh(existing, LockModeType.PESSIMISTIC_WRITE);

		if (!existing.getPayloadSha256().equals(fingerprint)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 이벤트 ID로 다른 거래 내용이 수신되었습니다.");
		}

		// 재수신으로 처리 상태·재시도 시각·버전을 변경하지 않는다.
	}
}