package com.wonday.farm.banking.callback.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox.Status;
import com.wonday.farm.banking.callback.repository.WonbankCallbackInboxRepository;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("원뱅킹 콜백 재예약 저장 단위 테스트")
class WonbankCallbackRetryStoreTest {

	private static final long INBOX_ID = 1L;

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private final WonbankCallbackInboxRepository inboxes = mock(WonbankCallbackInboxRepository.class);

	private final EntityManager entityManager = mock(EntityManager.class);

	private final WonbankCallbackRetryStore store = new WonbankCallbackRetryStore(inboxes, entityManager,
		Clock.fixed(NOW, ZoneOffset.UTC));

	private WonbankCallbackInbox stored;

	@BeforeEach
	void setUp() {
		WonbankCallbackJson json = new WonbankCallbackJson(new ObjectMapper());

		WonbankTransactionSucceededEvent event = new WonbankTransactionSucceededEvent(1,
			"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", "TRANSACTION_SUCCEEDED", NOW.atOffset(ZoneOffset.UTC), "FARM",
			"bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "SALARY", "salary:31", "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
			"dddddddd-dddd-4ddd-8ddd-dddddddddddd", 120_000L, "KRW", "SUCCEEDED", NOW.atOffset(ZoneOffset.UTC));

		stored = WonbankCallbackInbox.received(event.eventRef(), event.transactionRef(), event.transactionType(),
			event.businessReference(), json.encode(event), json.fingerprint(event), NOW_UTC.minusSeconds(10));

		when(inboxes.findByIdForUpdate(INBOX_ID)).thenReturn(Optional.of(stored));
	}

	@ParameterizedTest
	@CsvSource({"0, 30", "1, 60", "2, 120", "3, 240", "4, 300", "50, 300"})
	@DisplayName("실패 횟수에 따라 재시도 간격을 늘리되 최대 300초로 제한한다")
	void schedulesExponentialRetry(long previousCount, long expectedSeconds) {
		ReflectionTestUtils.setField(stored, "attemptCount", previousCount);

		store.defer(INBOX_ID);

		assertThat(stored.getStatus()).isEqualTo(Status.PENDING);
		assertThat(stored.getAttemptCount()).isEqualTo(previousCount + 1L);
		assertThat(stored.getNextAttemptAt()).isEqualTo(NOW_UTC.plusSeconds(expectedSeconds));
		assertThat(stored.getLastErrorCode()).isEqualTo("CALLBACK_PROCESSING_FAILED");

		verify(entityManager).refresh(stored, LockModeType.PESSIMISTIC_WRITE);
		verify(inboxes).flush();
	}

	@Test
	@DisplayName("같은 시점에 재예약을 반복해도 실패 횟수는 한 번만 증가한다")
	void doesNotScheduleTwice() {
		store.defer(INBOX_ID);

		LocalDateTime firstNextAttemptAt = stored.getNextAttemptAt();

		store.defer(INBOX_ID);

		assertThat(stored.getAttemptCount()).isEqualTo(1L);
		assertThat(stored.getNextAttemptAt()).isEqualTo(firstNextAttemptAt);

		verify(inboxes).flush();
	}

	@ParameterizedTest
	@CsvSource({"-1, true", "0, true", "1, false"})
	@DisplayName("처리 예정 시각부터 재예약할 수 있고 그 전에는 변경하지 않는다")
	void checksRetryBoundary(long remainingMicros, boolean expectedScheduled) {
		ReflectionTestUtils.setField(stored, "nextAttemptAt", NOW_UTC.plusNanos(remainingMicros * 1000L));

		store.defer(INBOX_ID);

		assertThat(stored.getAttemptCount()).isEqualTo(expectedScheduled ? 1L : 0L);

		if (expectedScheduled) {
			assertThat(stored.getNextAttemptAt()).isEqualTo(NOW_UTC.plusSeconds(30));
			verify(inboxes).flush();
		} else {
			verify(inboxes, never()).flush();
		}
	}

	@Test
	@DisplayName("이미 처리된 이벤트는 재예약하지 않는다")
	void skipsProcessedEvent() {
		stored.markProcessed(NOW_UTC.minusSeconds(5));

		store.defer(INBOX_ID);

		assertThat(stored.getStatus()).isEqualTo(Status.PROCESSED);
		assertThat(stored.getAttemptCount()).isZero();
		assertThat(stored.getLastErrorCode()).isNull();

		verify(inboxes, never()).flush();
	}

	@Test
	@DisplayName("수신 기록이 없으면 재예약하지 않는다")
	void skipsMissingEvent() {
		when(inboxes.findByIdForUpdate(INBOX_ID)).thenReturn(Optional.empty());

		store.defer(INBOX_ID);

		verify(inboxes, never()).flush();
	}
}