package com.wonday.farm.banking.callback.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;
import com.wonday.farm.testsupport.MySqlTestDatabase;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = {"farm.wonbank.enabled=false", "farm.wonbank.salary-payment.background-enabled=false",
	"farm.wonbank.callback.processing-enabled=false", "farm.wonbank.callback.batch-size=1"})
@Import(MySqlTestDatabase.class)
@DisplayName("원뱅킹 콜백 동시 수신·재처리 MySQL 통합 테스트")
class WonbankCallbackInboxIntegrationTest {

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private final String eventRef = UUID.randomUUID().toString();
	private final String secondEventRef = UUID.randomUUID().toString();
	private final String transactionRef = UUID.randomUUID().toString();

	private final AtomicReference<Instant> currentTime = new AtomicReference<>(NOW);

	@Autowired
	private WonbankCallbackReceiveService receiver;

	@Autowired
	private WonbankCallbackBatchService batches;

	@Autowired
	private WonbankCallbackCandidateReader candidates;

	@Autowired
	private JdbcTemplate jdbc;

	@MockitoSpyBean
	private WonbankCallbackJson json;

	@MockitoBean(name = "farmWonbankClock")
	private Clock clock;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("farm.identity.encryption-key", () -> key(11));
		registry.add("farm.identity.hmac-key", () -> key(12));
		registry.add("farm.wonbank.request-hmac-key", () -> key(13));
		registry.add("farm.salary-account.encryption-key", () -> key(14));
	}

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenAnswer(invocation -> currentTime.get());
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("""
			delete from wonbank_callback_inbox
			where event_ref in (?, ?)
			""", eventRef, secondEventRef);
	}

	@Test
	@DisplayName("동일 이벤트의 동시 INSERT는 모두 수신 성공하고 행은 한 건이다")
	void concurrentSameEventCreatesOneRow() throws Exception {
		String payload = json.encode(salaryEvent(120_000L));

		List<String> outcomes = receiveConcurrently(payload, payload);

		assertThat(outcomes).containsExactlyInAnyOrder("ACCEPTED", "ACCEPTED");

		assertThat(count(eventRef)).isEqualTo(1L);
		assertThat(status(eventRef)).isEqualTo("PENDING");
		assertThat(attemptCount(eventRef)).isZero();
	}

	@Test
	@DisplayName("같은 이벤트 ID에 다른 내용이 동시에 오면 한 건만 수신 성공한다")
	void concurrentDifferentContentsConflict() throws Exception {
		String firstPayload = json.encode(salaryEvent(120_000L));
		String secondPayload = json.encode(salaryEvent(120_001L));

		List<String> outcomes = receiveConcurrently(firstPayload, secondPayload);

		assertThat(outcomes).containsExactlyInAnyOrder("ACCEPTED", "CONFLICT");

		assertThat(count(eventRef)).isEqualTo(1L);

		String storedPayload = jdbc.queryForObject("""
			select payload from wonbank_callback_inbox
			where event_ref = ?
			""", String.class, eventRef);

		assertThat(storedPayload).isNotNull();

		long storedAmount = json.read(storedPayload).amount();

		assertThat(storedAmount).isIn(120_000L, 120_001L);
	}

	@Test
	@DisplayName("배치 크기가 1이어도 반복 실패 이벤트가 뒤의 정상 이벤트를 막지 않는다")
	void failedOldEventDoesNotStarveNewEvent() {
		// 존재하지 않는 지급 건을 참조하므로 처리 시 실패한다.
		receiver.receive(eventRef, json.encode(salaryEvent(120_000L)));

		currentTime.set(NOW.plusSeconds(1));

		// 1원 입금 성공 이벤트는 수신 기록만 완료하므로 정상 처리된다.
		receiver.receive(secondEventRef, json.encode(oneWonEvent()));

		long successfulInboxId = inboxId(secondEventRef);

		// 첫 실행은 오래된 실패 이벤트를 처리하고 30초 뒤로 재예약한다.
		batches.process();

		assertThat(status(eventRef)).isEqualTo("PENDING");
		assertThat(attemptCount(eventRef)).isEqualTo(1L);

		LocalDateTime nextAttemptAt = jdbc.queryForObject("""
			select next_attempt_at from wonbank_callback_inbox
			where event_ref = ?
			""", (result, rowNumber) -> result.getObject("next_attempt_at", LocalDateTime.class), eventRef);

		assertThat(nextAttemptAt).isEqualTo(LocalDateTime.ofInstant(NOW.plusSeconds(31), ZoneOffset.UTC));

		// 실패 이벤트도 다시 처리 가능한 시각으로 이동한다.
		currentTime.set(NOW.plusSeconds(31));

		// ID가 아닌 처리 예정 시각 순서이므로 정상 이벤트가 먼저 선택된다.
		assertThat(candidates.findCandidates(1)).containsExactly(successfulInboxId);

		batches.process();

		assertThat(status(secondEventRef)).isEqualTo("PROCESSED");
		assertThat(status(eventRef)).isEqualTo("PENDING");
		assertThat(attemptCount(eventRef)).isEqualTo(1L);
	}

	private List<String> receiveConcurrently(String firstPayload, String secondPayload) throws Exception {
		CountDownLatch beforeInsert = new CountDownLatch(2);

		// Store는 기존 행이 없을 때만 INSERT용 본문을 encode한다.
		// 두 요청이 모두 기존 행 없음 조회를 마친 뒤 INSERT하게 한다.
		doAnswer(invocation -> {
			WonbankTransactionSucceededEvent event = invocation.getArgument(0);

			if (eventRef.equals(event.eventRef())) {
				beforeInsert.countDown();

				if (!beforeInsert.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("동시 INSERT 준비 대기 실패");
				}
			}

			return invocation.callRealMethod();
		}).when(json).encode(any(WonbankTransactionSucceededEvent.class));

		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<String> first = executor.submit(() -> receiveOutcome(firstPayload));

			Future<String> second = executor.submit(() -> receiveOutcome(secondPayload));

			String firstOutcome = first.get(20, TimeUnit.SECONDS);
			String secondOutcome = second.get(20, TimeUnit.SECONDS);

			return List.of(firstOutcome, secondOutcome);
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private String receiveOutcome(String payload) {
		try {
			receiver.receive(eventRef, payload);
			return "ACCEPTED";
		} catch (ResponseStatusException exception) {
			if (exception.getStatusCode().value() == 409) {
				return "CONFLICT";
			}

			throw exception;
		}
	}

	private WonbankTransactionSucceededEvent salaryEvent(long amount) {
		return new WonbankTransactionSucceededEvent(1, eventRef, "TRANSACTION_SUCCEEDED", NOW.atOffset(ZoneOffset.UTC),
			"FARM", transactionRef, "SALARY", "salary:9223372036854775807", "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
			"dddddddd-dddd-4ddd-8ddd-dddddddddddd", amount, "KRW", "SUCCEEDED", NOW.atOffset(ZoneOffset.UTC));
	}

	private WonbankTransactionSucceededEvent oneWonEvent() {
		return new WonbankTransactionSucceededEvent(1, secondEventRef, "TRANSACTION_SUCCEEDED",
			NOW.atOffset(ZoneOffset.UTC), "FARM", UUID.randomUUID().toString(), "ONE_WON_VERIFICATION",
			UUID.randomUUID().toString(), "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
			"dddddddd-dddd-4ddd-8ddd-dddddddddddd", 1L, "KRW", "SUCCEEDED", NOW.atOffset(ZoneOffset.UTC));
	}

	private long count(String reference) {
		Long count = jdbc.queryForObject("""
			select count(*) from wonbank_callback_inbox
			where event_ref = ?
			""", Long.class, reference);

		if (count == null) {
			throw new IllegalStateException("수신 기록 건수 조회 실패");
		}

		return count.longValue();
	}

	private long inboxId(String reference) {
		Long id = jdbc.queryForObject("""
			select id from wonbank_callback_inbox
			where event_ref = ?
			""", Long.class, reference);

		if (id == null) {
			throw new IllegalStateException("수신 기록 ID 조회 실패");
		}

		return id.longValue();
	}

	private long attemptCount(String reference) {
		Long count = jdbc.queryForObject("""
			select attempt_count from wonbank_callback_inbox
			where event_ref = ?
			""", Long.class, reference);

		if (count == null) {
			throw new IllegalStateException("실패 횟수 조회 실패");
		}

		return count.longValue();
	}

	private String status(String reference) {
		return jdbc.queryForObject("""
			select status from wonbank_callback_inbox
			where event_ref = ?
			""", String.class, reference);
	}

	private static String key(int value) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, (byte)value);
		return Base64.getEncoder().encodeToString(bytes);
	}
}