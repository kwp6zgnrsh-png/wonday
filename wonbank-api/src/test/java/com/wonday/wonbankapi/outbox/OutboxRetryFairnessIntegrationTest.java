package com.wonday.wonbankapi.outbox;

import static org.assertj.core.api.Assertions.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.outbox.service.OutboxPublisher;
import com.wonday.wonbankapi.outbox.service.OutboxRelay;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@Import(OutboxRetryFairnessIntegrationTest.ClockConfig.class)
@DisplayName("outbox 실패 이벤트와 신규 이벤트의 처리 순서 통합 테스트")
class OutboxRetryFairnessIntegrationTest {

	private static final Instant START = Instant.parse("2026-12-04T00:00:00Z");

	private static final AtomicInteger CALLBACK_COUNT = new AtomicInteger();

	private static final ExecutorService CALLBACK_EXECUTOR = Executors.newCachedThreadPool();

	private static final HttpServer CALLBACK_SERVER = startCallbackServer();

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_outbox_fairness_test");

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
		properties.add("wonbank.notification.sse.heartbeat-enabled", () -> false);

		properties.add("wonbank.outbox.retry-base-seconds", () -> 1);
		properties.add("wonbank.outbox.retry-max-seconds", () -> 1);

		properties.add("wonbank.outbox.callback.farm-url", OutboxRetryFairnessIntegrationTest::callbackUrl);
		properties.add("wonbank.outbox.callback.farm-token", () -> "farm-fairness-test-token");
		properties.add("wonbank.outbox.callback.insurance-url", () -> "");
		properties.add("wonbank.outbox.callback.insurance-token", () -> "");
	}

	@Autowired
	private OutboxPublisher publisher;

	@Autowired
	private TransactionOutboxService outboxService;

	@Autowired
	private OutboxEventRepository events;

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
	private ObjectMapper objectMapper;

	@Autowired
	private MutableClock clock;

	@Autowired
	@Qualifier("notificationSseExecutor")
	private ThreadPoolTaskExecutor sseExecutor;

	private Long sourceAccountId;
	private Long destinationAccountId;

	@BeforeEach
	void setUp() {
		clock.set(START);
		CALLBACK_COUNT.set(0);

		notifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer receiver = customers.saveAndFlush(
			new BankCustomer("fairrecv", "test-password-hash", "순서 테스트 고객", "01012345678", NationalityType.DOMESTIC,
				nowUtc().minusDays(1)));

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("fairins", "test-password-hash", "순서 테스트 보험사", "0212345678",
				nowUtc().minusDays(1)));

		String sourceNumber = "1005000000001";

		BankAccount source = BankAccount.openInsurerVerificationAccount(insurer, "020",
			crypto.encrypt("020", sourceNumber), crypto.fingerprint("020", sourceNumber), "0001",
			nowUtc().minusDays(1));

		// 테스트 DB 전용 초기 재원이다.
		source.credit(100L);
		sourceAccountId = accounts.saveAndFlush(source).getId();

		String destinationNumber = "1002000000001";

		BankAccount destination = BankAccount.openCustomerAccount(receiver.getId(), "020",
			crypto.encrypt("020", destinationNumber), crypto.fingerprint("020", destinationNumber), "0001",
			nowUtc().minusDays(1));

		destinationAccountId = accounts.saveAndFlush(destination).getId();
	}

	@AfterEach
	void waitForSseTasks() {
		org.awaitility.Awaitility.await()
			.pollInterval(Duration.ofMillis(10))
			.atMost(Duration.ofSeconds(10))
			.until(() -> sseExecutor.getActiveCount() == 0 && sseExecutor.getThreadPoolExecutor().getQueue().isEmpty());
	}

	@AfterAll
	static void stopCallbackServer() throws InterruptedException {
		CALLBACK_SERVER.stop(0);
		CALLBACK_EXECUTOR.shutdownNow();
		CALLBACK_EXECUTOR.awaitTermination(5, TimeUnit.SECONDS);
	}

	@Test
	@Timeout(30)
	@DisplayName("배치 1·재시도 1초에서 첫 콜백이 계속 실패해도 뒤의 내부 거래를 발행한다")
	void retryDoesNotStarveFollowingInternalEvent() throws Exception {
		// t0: 가장 작은 ID의 외부 통지 이벤트를 생성한다.
		Long failedEventId = createCommittedEvent(true);

		// t1: 뒤에 처리될 원뱅킹 내부 이벤트를 생성한다.
		clock.advance(Duration.ofSeconds(1));
		Long internalEventId = createCommittedEvent(false);

		assertThat(failedEventId).isLessThan(internalEventId);

		FinancialState before = financialState();

		OutboxRelay relay = new OutboxRelay(publisher, 1);
		ExecutorService worker = Executors.newSingleThreadExecutor();

		try {
			// t1: 첫 이벤트를 처리하지만 콜백이 503을 반환한다.
			runRelay(worker, relay);

			OutboxEvent failed = events.findById(failedEventId).orElseThrow();

			assertThat(failed.getStatus()).isEqualTo(OutboxEvent.Status.FAILED);
			assertThat(failed.getLastErrorCode()).isEqualTo("CALLBACK_HTTP_503");
			assertThat(failed.getAttemptCount()).isEqualTo(1);
			assertThat(failed.getNextAttemptAt()).isEqualTo(nowUtc().plusSeconds(1));

			assertThat(CALLBACK_COUNT.get()).isEqualTo(1);
			assertThat(notifications.count()).isEqualTo(2L);

			OutboxEvent pendingInternal = events.findById(internalEventId).orElseThrow();

			assertThat(pendingInternal.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
			assertThat(pendingInternal.getNextAttemptAt()).isBefore(failed.getNextAttemptAt());

			// t2: 첫 이벤트의 재시도와 내부 이벤트가 모두 처리 가능하다.
			clock.advance(Duration.ofSeconds(1));

			runRelay(worker, relay);

			OutboxEvent publishedInternal = events.findById(internalEventId).orElseThrow();

			assertThat(publishedInternal.getStatus()).isEqualTo(OutboxEvent.Status.PUBLISHED);
			assertThat(publishedInternal.getAttemptCount()).isEqualTo(1);

			OutboxEvent stillFailed = events.findById(failedEventId).orElseThrow();

			assertThat(stillFailed.getStatus()).isEqualTo(OutboxEvent.Status.FAILED);
			assertThat(stillFailed.getAttemptCount()).isEqualTo(1);

			// 두 번째 실행은 실패 콜백 재시도가 아닌 내부 이벤트를 처리해야 한다.
			assertThat(CALLBACK_COUNT.get()).isEqualTo(1);
			assertThat(notifications.count()).isEqualTo(3L);

			// 실패 이벤트도 버리지 않고 다음 실행에서 다시 처리한다.
			runRelay(worker, relay);

			OutboxEvent retried = events.findById(failedEventId).orElseThrow();

			assertThat(retried.getStatus()).isEqualTo(OutboxEvent.Status.FAILED);
			assertThat(retried.getAttemptCount()).isEqualTo(2);
			assertThat(retried.getLastErrorCode()).isEqualTo("CALLBACK_HTTP_503");

			assertThat(CALLBACK_COUNT.get()).isEqualTo(2);
			assertThat(notifications.count()).isEqualTo(3L);
			assertThat(financialState()).isEqualTo(before);
		} finally {
			worker.shutdownNow();
			worker.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private void runRelay(ExecutorService worker, OutboxRelay relay) throws Exception {
		Future<?> execution = worker.submit(relay::relay);

		try {
			execution.get(8, TimeUnit.SECONDS);
		} finally {
			execution.cancel(true);
		}
	}

	private Long createCommittedEvent(boolean external) {
		TransactionTemplate template = new TransactionTemplate(transactionManager);

		return Objects.requireNonNull(template.execute(status -> {
			LocalDateTime completedAt = nowUtc();
			String businessRef = UUID.randomUUID().toString();

			BankTransaction transaction = external ?
				BankTransaction.requestOneWonVerification(ClientService.FARM, businessRef, sourceAccountId,
					destinationAccountId, "원뱅킹000123", completedAt) :
				BankTransaction.requestMockFunding(businessRef, destinationAccountId, 1_000L, completedAt);

			transaction = transactions.saveAndFlush(transaction);

			if (external) {
				BankAccount source = accounts.findById(sourceAccountId).orElseThrow();
				source.debit(transaction.getAmount());
			}

			BankAccount destination = accounts.findById(destinationAccountId).orElseThrow();

			destination.credit(transaction.getAmount());
			transaction.succeed(completedAt);
			transactions.saveAndFlush(transaction);

			if (external) {
				entries.saveAllAndFlush(
					List.of(BankEntry.debit(transaction, completedAt), BankEntry.credit(transaction, completedAt)));
			} else {
				entries.saveAndFlush(BankEntry.credit(transaction, completedAt));
			}

			return outboxService.recordSucceeded(transaction).getId();
		}));
	}

	private FinancialState financialState() {
		return new FinancialState(accounts.findById(sourceAccountId).orElseThrow().getBalance(),
			accounts.findById(destinationAccountId).orElseThrow().getBalance(),
			objectMapper.valueToTree(transactions.findAll(Sort.by("id"))),
			objectMapper.valueToTree(entries.findAll(Sort.by("id"))),
			objectMapper.valueToTree(requests.findAll(Sort.by("id"))));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private static String callbackUrl() {
		return "http://127.0.0.1:" + CALLBACK_SERVER.getAddress().getPort() + "/always-fails";
	}

	private static HttpServer startCallbackServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

			server.setExecutor(CALLBACK_EXECUTOR);
			server.createContext("/always-fails", OutboxRetryFairnessIntegrationTest::receive);
			server.start();

			return server;
		} catch (IOException exception) {
			throw new ExceptionInInitializerError(exception);
		}
	}

	private static void receive(HttpExchange exchange) throws IOException {
		try {
			exchange.getRequestBody().readAllBytes();
			CALLBACK_COUNT.incrementAndGet();
			exchange.sendResponseHeaders(503, -1);
		} finally {
			exchange.close();
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfig {

		@Bean
		@Primary
		MutableClock retryFairnessClock() {
			return new MutableClock(START);
		}
	}

	static final class MutableClock extends Clock {

		private final AtomicReference<Instant> current;
		private final ZoneId zone;

		MutableClock(Instant initial) {
			this(new AtomicReference<>(initial), ZoneOffset.UTC);
		}

		private MutableClock(AtomicReference<Instant> current, ZoneId zone) {
			this.current = current;
			this.zone = zone;
		}

		void set(Instant instant) {
			current.set(instant);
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
			return new MutableClock(current, zone);
		}

		@Override
		public Instant instant() {
			return current.get();
		}
	}

	private record FinancialState(long sourceBalance, long destinationBalance, JsonNode transactions, JsonNode entries,
								  JsonNode idempotencyRequests) {
	}
}