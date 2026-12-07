package com.wonday.farm.banking.callback.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox;
import com.wonday.farm.banking.callback.repository.WonbankCallbackInboxRepository;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
public class WonbankCallbackInboxStore {

	private final WonbankCallbackInboxRepository inboxes;
	private final WonbankCallbackJson json;
	private final EntityManager entityManager;
	private final Clock clock;

	public WonbankCallbackInboxStore(WonbankCallbackInboxRepository inboxes, WonbankCallbackJson json,
		EntityManager entityManager, @Qualifier("farmWonbankClock") Clock clock) {
		this.inboxes = inboxes;
		this.json = json;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public void receive(WonbankTransactionSucceededEvent event) {
		Objects.requireNonNull(event, "검증된 이벤트가 필요합니다.");

		String fingerprint = json.fingerprint(event);

		Optional<WonbankCallbackInbox> existing = inboxes.findLockedByEventRef(event.eventRef());

		if (existing.isPresent()) {
			requireSameEvent(existing.orElseThrow(), fingerprint);
			return;
		}

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);

		WonbankCallbackInbox inbox = WonbankCallbackInbox.received(event.eventRef(), event.transactionRef(),
			event.transactionType(), event.businessReference(), json.encode(event), fingerprint, nowUtc);

		// 동시 INSERT의 UNIQUE 충돌도 이 트랜잭션 안에서 발생시킨다.
		inboxes.saveAndFlush(inbox);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean confirmExisting(WonbankTransactionSucceededEvent event) {
		Objects.requireNonNull(event, "검증된 이벤트가 필요합니다.");

		Optional<WonbankCallbackInbox> existing = inboxes.findLockedByEventRef(event.eventRef());

		if (existing.isEmpty()) {
			return false;
		}

		requireSameEvent(existing.orElseThrow(), json.fingerprint(event));

		return true;
	}

	private void requireSameEvent(WonbankCallbackInbox existing, String fingerprint) {
		entityManager.refresh(existing, LockModeType.PESSIMISTIC_WRITE);

		if (!existing.hasSameFingerprint(fingerprint)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 이벤트 ID로 다른 거래 내용이 수신되었습니다.");
		}

		// 동일 이벤트 재수신으로 상태·재시도 시각·버전을 변경하지 않는다.
	}
}