package com.wonday.wonbankapi.outbox;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;
import com.wonday.wonbankapi.outbox.dto.ClaimedOutboxEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent.Status;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.outbox.service.OutboxLeaseService;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@Import(OutboxLeaseIntegrationTest.ClockConfiguration.class)
@DisplayName("outbox 선점 및 만료 복구 MySQL 통합 테스트")
class OutboxLeaseIntegrationTest {

	private static final Instant BASE_INSTANT = Instant.parse("2026-12-01T15:00:00.123456Z");

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_outbox_lease_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
		properties.add("wonbank.account.bank-code", () -> "020");

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> "");
		properties.add("wonbank.insurer.operating-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");

		properties.add("wonbank.outbox.enabled", () -> false);
		properties.add("wonbank.outbox.lease-seconds", () -> 60);
		properties.add("wonbank.outbox.retry-base-seconds", () -> 5);
		properties.add("wonbank.outbox.retry-max-seconds", () -> 300);
	}

	@Autowired
	private OutboxLeaseService service;

	@Autowired
	private TransactionOutboxService outboxService;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private BankNotificationRepository notifications;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private MutableClock clock;

	@MockitoSpyBean
	private OutboxEventRepository events;

	private Long accountId;

	@BeforeEach
	void setUp() {
		clock.set(BASE_INSTANT);

		notifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer customer = customers.saveAndFlush(
			new BankCustomer("lease-user", "test-password-hash", "이벤트 테스트 고객", "01012345678", NationalityType.DOMESTIC,
				nowUtc().minusDays(1)));

		String number = "1002123456789";

		BankAccount account = BankAccount.openCustomerAccount(customer.getId(), "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), "6789", nowUtc().minusDays(1));

		accountId = accounts.saveAndFlush(account).getId();
	}

	@AfterEach
	void verifiesMoneyWasNotChangedByLeaseProcessing() {
		long transactionCount = transactions.count();

		assertThat(accounts.findById(accountId).orElseThrow().getBalance()).isEqualTo(transactionCount * 1_000L);

		assertThat(entries.count()).isEqualTo(transactionCount);
		assertThat(events.count()).isEqualTo(transactionCount);
		assertThat(requests.count()).isZero();
		assertThat(notifications.count()).isZero();

		assertThat(transactions.findAll()).allSatisfy(
			transaction -> assertThat(transaction.getStatus()).isEqualTo(BankTransaction.Status.SUCCEEDED));
	}

	@Test
	@DisplayName("대기 이벤트를 선점하면 처리 상태·작업 토큰·만료 시각을 커밋한다")
	void commitsClaimState() {
		Long eventId = createEvent();
		OutboxEvent original = events.findById(eventId).orElseThrow();

		ClaimedOutboxEvent claimed = service.claimNext().orElseThrow();

		OutboxEvent stored = events.findById(eventId).orElseThrow();

		assertThat(claimed.eventId()).isEqualTo(eventId);
		assertThat(stored.getStatus()).isEqualTo(Status.PROCESSING);
		assertThat(stored.getAttemptCount()).isEqualTo(1);
		assertThat(stored.getLockToken()).isEqualTo(claimed.lockToken());
		assertThat(stored.getLockedUntil()).isEqualTo(nowUtc().plusSeconds(60));
		assertThat(stored.getPublishedAt()).isNull();

		assertThat(stored.getEventRef()).isEqualTo(original.getEventRef());
		assertThat(stored.getPayload()).isEqualTo(original.getPayload());

		assertThat(service.claimNext()).isEmpty();
	}

	@Test
	@DisplayName("같은 이벤트를 동시에 선점해도 한 작업자만 성공한다")
	void concurrentClaimHasOneWinner() throws Exception {
		Long eventId = createEvent();

		List<Optional<ClaimedOutboxEvent>> results = concurrently(service::claimNext, service::claimNext);

		List<ClaimedOutboxEvent> winners = results.stream().flatMap(Optional::stream).toList();

		assertThat(winners).hasSize(1);
		assertThat(winners.getFirst().eventId()).isEqualTo(eventId);

		OutboxEvent stored = events.findById(eventId).orElseThrow();

		assertThat(stored.getStatus()).isEqualTo(Status.PROCESSING);
		assertThat(stored.getAttemptCount()).isEqualTo(1);
		assertThat(stored.getLockToken()).isEqualTo(winners.getFirst().lockToken());
	}

	@Test
	@DisplayName("이벤트가 두 건이면 동시 작업자가 서로 다른 이벤트를 선점한다")
	void concurrentWorkersClaimDifferentEvents() throws Exception {
		Long firstId = createEvent();
		Long secondId = createEvent();

		List<Optional<ClaimedOutboxEvent>> results = concurrently(service::claimNext, service::claimNext);

		List<ClaimedOutboxEvent> claimed = results.stream().flatMap(Optional::stream).toList();

		assertThat(claimed).extracting(ClaimedOutboxEvent::eventId).containsExactlyInAnyOrder(firstId, secondId);

		assertThat(claimed).extracting(ClaimedOutboxEvent::lockToken).doesNotHaveDuplicates();

		assertThat(events.findAll()).allSatisfy(event -> {
			assertThat(event.getStatus()).isEqualTo(Status.PROCESSING);
			assertThat(event.getAttemptCount()).isEqualTo(1);
		});
	}

	@Test
	@DisplayName("완료된 이벤트는 잠금을 해제하고 시간이 지나도 다시 선점되지 않는다")
	void publishedEventCannotBeClaimedAgain() {
		Long eventId = createEvent();
		ClaimedOutboxEvent claimed = service.claimNext().orElseThrow();

		LocalDateTime completedAt = nowUtc();

		assertThat(service.markPublished(claimed)).isTrue();

		OutboxEvent stored = events.findById(eventId).orElseThrow();

		assertThat(stored.getStatus()).isEqualTo(Status.PUBLISHED);
		assertThat(stored.getPublishedAt()).isEqualTo(completedAt);
		assertThat(stored.getLockToken()).isNull();
		assertThat(stored.getLockedUntil()).isNull();
		assertThat(stored.getLastErrorCode()).isNull();

		assertThat(service.markPublished(claimed)).isFalse();
		assertThat(service.markRetryable(claimed, "DELIVERY_FAILED")).isFalse();

		clock.advance(Duration.ofSeconds(61));

		assertThat(service.claimNext()).isEmpty();

		assertThat(events.findById(eventId).orElseThrow().getPublishedAt()).isEqualTo(completedAt);
	}

	@Test
	@DisplayName("실패 후 재시도 시각 이전에는 선점하지 않고 정확한 시각부터 재선점한다")
	void respectsRetryTimeBoundary() {
		Long eventId = createEvent();
		ClaimedOutboxEvent first = service.claimNext().orElseThrow();

		LocalDateTime retryAt = nowUtc().plusSeconds(5);

		assertThat(service.markRetryable(first, "DELIVERY_FAILED")).isTrue();

		OutboxEvent failed = events.findById(eventId).orElseThrow();

		assertThat(failed.getStatus()).isEqualTo(Status.FAILED);
		assertThat(failed.getNextAttemptAt()).isEqualTo(retryAt);
		assertThat(failed.getLastErrorCode()).isEqualTo("DELIVERY_FAILED");
		assertThat(failed.getLockToken()).isNull();
		assertThat(failed.getLockedUntil()).isNull();
		assertThat(failed.getPublishedAt()).isNull();

		String originalRef = failed.getEventRef();
		String originalPayload = failed.getPayload();

		assertThat(service.markPublished(first)).isFalse();
		assertThat(service.claimNext()).isEmpty();

		clock.advance(Duration.ofSeconds(5).minusNanos(1_000));

		assertThat(service.claimNext()).isEmpty();

		clock.advance(Duration.ofNanos(1_000));

		ClaimedOutboxEvent second = service.claimNext().orElseThrow();

		assertThat(second.eventId()).isEqualTo(eventId);
		assertThat(second.attemptCount()).isEqualTo(2);
		assertThat(second.lockToken()).isNotEqualTo(first.lockToken());
		assertThat(second.eventRef()).isEqualTo(originalRef);
		assertThat(second.payload()).isEqualTo(originalPayload);

		// 이전 시도의 토큰으로 새 시도를 완료할 수 없다.
		assertThat(service.markPublished(first)).isFalse();

		assertThat(service.markPublished(second)).isTrue();

		OutboxEvent published = events.findById(eventId).orElseThrow();

		assertThat(published.getStatus()).isEqualTo(Status.PUBLISHED);
		assertThat(published.getLastErrorCode()).isNull();
	}

	@Test
	@DisplayName("처리 기한이 정확히 만료되면 재선점하고 이전 작업자의 상태 변경을 거절한다")
	void reclaimsExpiredLeaseAndRejectsOldWorker() {
		Long eventId = createEvent();
		ClaimedOutboxEvent first = service.claimNext().orElseThrow();

		clock.advance(Duration.ofSeconds(60).minusNanos(1_000));

		assertThat(service.claimNext()).isEmpty();

		clock.advance(Duration.ofNanos(1_000));

		// 다른 작업자가 재선점하기 전이라도 만료된 작업자는 완료할 수 없다.
		assertThat(service.markPublished(first)).isFalse();
		assertThat(service.markRetryable(first, "DELIVERY_FAILED")).isFalse();

		ClaimedOutboxEvent second = service.claimNext().orElseThrow();

		assertThat(second.eventId()).isEqualTo(eventId);
		assertThat(second.attemptCount()).isEqualTo(2);
		assertThat(second.lockToken()).isNotEqualTo(first.lockToken());

		assertThat(service.markPublished(first)).isFalse();
		assertThat(service.markRetryable(first, "DELIVERY_FAILED")).isFalse();

		OutboxEvent stillProcessing = events.findById(eventId).orElseThrow();

		assertThat(stillProcessing.getStatus()).isEqualTo(Status.PROCESSING);
		assertThat(stillProcessing.getLockToken()).isEqualTo(second.lockToken());

		assertThat(service.markPublished(second)).isTrue();
	}

	@Test
	@DisplayName("처리 기한이 남아 있어도 다른 작업 토큰으로는 완료·재시도를 기록할 수 없다")
	void rejectsDifferentLockToken() {
		Long eventId = createEvent();
		ClaimedOutboxEvent claimed = service.claimNext().orElseThrow();

		// 생성되는 작업 토큰은 UUID이므로 이 문자열과 일치할 수 없다.
		ClaimedOutboxEvent wrongToken = new ClaimedOutboxEvent(claimed.eventId(), claimed.eventRef(),
			claimed.transactionId(), claimed.eventType(), claimed.payload(), "different-token", claimed.attemptCount(),
			claimed.occurredAt(), claimed.lockedUntil());

		assertThat(service.markPublished(wrongToken)).isFalse();
		assertThat(service.markRetryable(wrongToken, "DELIVERY_FAILED")).isFalse();

		OutboxEvent stored = events.findById(eventId).orElseThrow();

		assertThat(stored.getStatus()).isEqualTo(Status.PROCESSING);
		assertThat(stored.getLockToken()).isEqualTo(claimed.lockToken());
		assertThat(stored.getLastErrorCode()).isNull();

		assertThat(service.markPublished(claimed)).isTrue();
	}

	@Test
	@DisplayName("동일 작업의 완료와 실패가 경합하면 한 상태 변경만 반영된다")
	void concurrentPublishAndRetryHaveOneWinner() throws Exception {
		Long eventId = createEvent();
		ClaimedOutboxEvent claimed = service.claimNext().orElseThrow();

		List<Boolean> results = concurrently(() -> service.markPublished(claimed),
			() -> service.markRetryable(claimed, "DELIVERY_FAILED"));

		assertThat(results).containsExactlyInAnyOrder(true, false);

		OutboxEvent stored = events.findById(eventId).orElseThrow();

		assertThat(stored.getLockToken()).isNull();
		assertThat(stored.getLockedUntil()).isNull();
		assertThat(stored.getAttemptCount()).isEqualTo(1);

		if (results.get(0)) {
			assertThat(stored.getStatus()).isEqualTo(Status.PUBLISHED);
			assertThat(stored.getPublishedAt()).isNotNull();
			assertThat(stored.getLastErrorCode()).isNull();
		} else {
			assertThat(stored.getStatus()).isEqualTo(Status.FAILED);
			assertThat(stored.getPublishedAt()).isNull();
			assertThat(stored.getLastErrorCode()).isEqualTo("DELIVERY_FAILED");
		}
	}

	@Test
	@DisplayName("선점 직후 조회가 실패하면 선점 상태와 시도 횟수도 함께 롤백한다")
	void claimReadFailureRollsBackClaimUpdate() {
		Long eventId = createEvent();

		IllegalStateException failure = new IllegalStateException("테스트용 선점 후 조회 실패");

		doThrow(failure).when(events).findById(eventId);

		assertThatThrownBy(service::claimNext).isSameAs(failure);

		// findById에만 실패를 주입했으므로 실제 DB 상태는 findAll로 확인한다.
		OutboxEvent stored = events.findAll().getFirst();

		assertThat(stored.getId()).isEqualTo(eventId);
		assertThat(stored.getStatus()).isEqualTo(Status.PENDING);
		assertThat(stored.getAttemptCount()).isZero();
		assertThat(stored.getLockToken()).isNull();
		assertThat(stored.getLockedUntil()).isNull();
		assertThat(stored.getPublishedAt()).isNull();
	}

	private Long createEvent() {
		TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

		return Objects.requireNonNull(transactionTemplate.execute(status -> {
			BankAccount account = accounts.findById(accountId).orElseThrow();

			LocalDateTime completedAt = nowUtc();

			BankTransaction transaction = BankTransaction.requestMockFunding(UUID.randomUUID().toString(), accountId,
				1_000L, completedAt);

			transaction = transactions.saveAndFlush(transaction);

			account.credit(1_000L);
			transaction.succeed(completedAt);
			transactions.saveAndFlush(transaction);

			entries.saveAndFlush(BankEntry.credit(transaction, completedAt));

			return outboxService.recordSucceeded(transaction).getId();
		}));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private <T> List<T> concurrently(Callable<T> firstAction, Callable<T> secondAction) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try {
			Future<T> first = executor.submit(() -> {
				awaitStart(ready, start);
				return firstAction.call();
			});

			Future<T> second = executor.submit(() -> {
				awaitStart(ready, start);
				return secondAction.call();
			});

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
		} finally {
			start.countDown();
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private void awaitStart(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
		ready.countDown();

		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("outbox 동시 처리 시작 대기 시간 초과");
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfiguration {

		@Bean
		@Primary
		MutableClock outboxTestClock() {
			return new MutableClock(BASE_INSTANT, ZoneId.of("Asia/Seoul"));
		}
	}

	@NullMarked
	static final class MutableClock extends Clock {

		private final AtomicReference<Instant> current;
		private final ZoneId zone;

		MutableClock(Instant instant, ZoneId zone) {
			this(new AtomicReference<>(instant), zone);
		}

		private MutableClock(AtomicReference<Instant> current, ZoneId zone) {
			this.current = Objects.requireNonNull(current);
			this.zone = Objects.requireNonNull(zone);
		}

		void set(Instant instant) {
			current.set(Objects.requireNonNull(instant));
		}

		void advance(Duration duration) {
			current.updateAndGet(instant -> instant.plus(duration));
		}

		@Override
		public ZoneId getZone() {
			return zone;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			// 시간대가 달라도 같은 테스트 시계를 공유한다.
			return new MutableClock(current, zone);
		}

		@Override
		public Instant instant() {
			return current.get();
		}
	}
}