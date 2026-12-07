package com.wonday.farm.banking.callback.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox.Status;
import com.wonday.farm.banking.callback.repository.WonbankCallbackInboxRepository;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("원뱅킹 콜백 수신함 저장 서비스 단위 테스트")
class WonbankCallbackInboxStoreTest {

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private static final String EVENT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private final WonbankCallbackInboxRepository inboxes = mock(WonbankCallbackInboxRepository.class);

	private final EntityManager entityManager = mock(EntityManager.class);

	private final WonbankCallbackJson json = new WonbankCallbackJson(new ObjectMapper());

	private final WonbankCallbackInboxStore store = new WonbankCallbackInboxStore(inboxes, json, entityManager,
		Clock.fixed(NOW, ZoneOffset.UTC));

	@Test
	@DisplayName("신규 이벤트를 PENDING과 정규화한 본문·지문으로 저장한다")
	void storesNewEvent() {
		WonbankTransactionSucceededEvent event = event(120_000L);

		when(inboxes.findLockedByEventRef(EVENT_REF)).thenReturn(Optional.empty());

		store.receive(event);

		ArgumentCaptor<WonbankCallbackInbox> captor = ArgumentCaptor.forClass(WonbankCallbackInbox.class);

		verify(inboxes).saveAndFlush(captor.capture());

		WonbankCallbackInbox saved = captor.getValue();

		assertThat(saved.getEventRef()).isEqualTo(EVENT_REF);
		assertThat(saved.getTransactionRef()).isEqualTo(event.transactionRef());
		assertThat(saved.getTransactionType()).isEqualTo("SALARY");
		assertThat(saved.getBusinessReference()).isEqualTo("salary:31");
		assertThat(saved.getStatus()).isEqualTo(Status.PENDING);
		assertThat(saved.getReceivedAt()).isEqualTo(NOW_UTC);
		assertThat(saved.getNextAttemptAt()).isEqualTo(NOW_UTC);
		assertThat(saved.getProcessedAt()).isNull();
		assertThat(saved.getAttemptCount()).isZero();

		assertThat(json.read(saved.getPayload())).isEqualTo(event);
		assertThat(saved.getPayloadSha256()).isEqualTo(json.fingerprint(event));
	}

	@ParameterizedTest
	@EnumSource(Status.class)
	@DisplayName("동일 이벤트 재수신은 기존 처리 상태와 재시도 정보를 유지한다")
	void preservesExistingEvent(Status status) {
		WonbankTransactionSucceededEvent event = event(120_000L);
		WonbankCallbackInbox existing = inbox(event);

		if (status == Status.PROCESSED) {
			existing.markProcessed(NOW_UTC.minusSeconds(5));
		} else {
			existing.defer("CALLBACK_TEMPORARY_FAILURE", NOW_UTC.plusSeconds(30), NOW_UTC.minusSeconds(1));
		}

		LocalDateTime processedAt = existing.getProcessedAt();
		LocalDateTime nextAttemptAt = existing.getNextAttemptAt();
		long attemptCount = existing.getAttemptCount();
		String lastErrorCode = existing.getLastErrorCode();

		when(inboxes.findLockedByEventRef(EVENT_REF)).thenReturn(Optional.of(existing));

		store.receive(event);

		assertThat(existing.getStatus()).isEqualTo(status);
		assertThat(existing.getProcessedAt()).isEqualTo(processedAt);
		assertThat(existing.getNextAttemptAt()).isEqualTo(nextAttemptAt);
		assertThat(existing.getAttemptCount()).isEqualTo(attemptCount);
		assertThat(existing.getLastErrorCode()).isEqualTo(lastErrorCode);

		verify(entityManager).refresh(existing, LockModeType.PESSIMISTIC_WRITE);

		verify(inboxes, never()).saveAndFlush(any(WonbankCallbackInbox.class));
	}

	@Test
	@DisplayName("같은 이벤트 ID에 금액이 다르면 409로 거절한다")
	void rejectsDifferentEventContent() {
		WonbankCallbackInbox existing = inbox(event(120_001L));

		when(inboxes.findLockedByEventRef(EVENT_REF)).thenReturn(Optional.of(existing));

		assertThatThrownBy(() -> store.receive(event(120_000L))).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(409));

		verify(inboxes, never()).saveAndFlush(any(WonbankCallbackInbox.class));
	}

	@Test
	@DisplayName("충돌 확인 시 동일 이벤트가 있으면 true를 반환한다")
	void confirmsSameExistingEvent() {
		WonbankTransactionSucceededEvent event = event(120_000L);
		WonbankCallbackInbox existing = inbox(event);

		when(inboxes.findLockedByEventRef(EVENT_REF)).thenReturn(Optional.of(existing));

		assertThat(store.confirmExisting(event)).isTrue();

		verify(inboxes, never()).saveAndFlush(any(WonbankCallbackInbox.class));
	}

	@Test
	@DisplayName("충돌 확인 시 기존 이벤트가 없으면 false를 반환한다")
	void returnsFalseWhenEventDoesNotExist() {
		when(inboxes.findLockedByEventRef(EVENT_REF)).thenReturn(Optional.empty());

		assertThat(store.confirmExisting(event(120_000L))).isFalse();
	}

	private WonbankCallbackInbox inbox(WonbankTransactionSucceededEvent event) {
		return WonbankCallbackInbox.received(event.eventRef(), event.transactionRef(), event.transactionType(),
			event.businessReference(), json.encode(event), json.fingerprint(event), NOW_UTC.minusSeconds(10));
	}

	private static WonbankTransactionSucceededEvent event(long amount) {
		OffsetDateTime time = OffsetDateTime.parse("2026-12-07T12:00:00+09:00");

		return new WonbankTransactionSucceededEvent(1, EVENT_REF, "TRANSACTION_SUCCEEDED", time, "FARM",
			"bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "SALARY", "salary:31", "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
			"dddddddd-dddd-4ddd-8ddd-dddddddddddd", amount, "KRW", "SUCCEEDED", time);
	}
}