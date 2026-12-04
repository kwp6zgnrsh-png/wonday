package com.wonday.wonbankapi.outbox;

import static org.assertj.core.api.Assertions.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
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
@DisplayName("콜백 본문 중단 시 outbox 발행 복구 통합 테스트")
class OutboxCallbackTimeoutIntegrationTest {

	private static final CountDownLatch HEADERS_SENT = new CountDownLatch(1);

	private static final CountDownLatch RELEASE_RESPONSE = new CountDownLatch(1);

	private static final ConcurrentLinkedQueue<String> CALLBACK_PATHS = new ConcurrentLinkedQueue<>();

	private static final ExecutorService CALLBACK_EXECUTOR = Executors.newCachedThreadPool();

	private static final HttpServer CALLBACK_SERVER = startCallbackServer();

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_callback_timeout_test");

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

		// 자동 스케줄러 대신 단일 워커에서 relay를 직접 호출한다.
		properties.add("wonbank.outbox.enabled", () -> false);
		properties.add("wonbank.notification.sse.heartbeat-enabled", () -> false);

		properties.add("wonbank.outbox.callback.connect-timeout-seconds", () -> 1);
		properties.add("wonbank.outbox.callback.request-timeout-seconds", () -> 1);
		properties.add("wonbank.outbox.lease-seconds", () -> 60);

		// 이번 테스트는 HTTP 중단만 검증한다.
		// 첫 이벤트가 두 번째 실행 전에 재시도 대상이 되지 않게 한다.
		properties.add("wonbank.outbox.retry-base-seconds", () -> 60);
		properties.add("wonbank.outbox.retry-max-seconds", () -> 60);

		properties.add("wonbank.outbox.callback.farm-url", () -> callbackUrl("/stalled"));
		properties.add("wonbank.outbox.callback.farm-token", () -> "farm-timeout-test-token");
		properties.add("wonbank.outbox.callback.insurance-url", () -> callbackUrl("/normal"));
		properties.add("wonbank.outbox.callback.insurance-token", () -> "insurance-timeout-test-token");
	}

	@Autowired
	private OutboxPublisher publisher;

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
	private OutboxEventRepository events;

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
	private Clock clock;

	@Autowired
	@Qualifier("notificationSseExecutor")
	private ThreadPoolTaskExecutor sseExecutor;

	private Long sourceAccountId;
	private Long destinationAccountId;

	@BeforeEach
	void setUp() {
		CALLBACK_PATHS.clear();

		notifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer receiver = customers.saveAndFlush(
			new BankCustomer("timeoutrecv", "test-password-hash", "콜백 테스트 고객", "01012345678", NationalityType.DOMESTIC,
				nowUtc().minusDays(1)));

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("timeoutins", "test-password-hash", "콜백 테스트 보험사", "0212345678",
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
	void waitForSseTasks() throws InterruptedException {
		RELEASE_RESPONSE.countDown();

		// 비동기 SSE 조회가 다음 테스트나 컨텍스트 정리와 겹치지 않게 한다.
		org.awaitility.Awaitility.await()
			.pollInterval(java.time.Duration.ofMillis(10))
			.atMost(java.time.Duration.ofSeconds(10))
			.until(() -> sseExecutor.getActiveCount() == 0 && sseExecutor.getThreadPoolExecutor().getQueue().isEmpty());
	}

	@AfterAll
	static void stopCallbackServer() throws InterruptedException {
		RELEASE_RESPONSE.countDown();
		CALLBACK_SERVER.stop(0);
		CALLBACK_EXECUTOR.shutdownNow();
		CALLBACK_EXECUTOR.awaitTermination(5, TimeUnit.SECONDS);
	}

	@Test
	@Timeout(30)
	@DisplayName("첫 콜백 본문이 멈춰도 재시도를 예약하고 같은 워커가 다음 이벤트를 발행한다")
	void stalledBodyDoesNotBlockFollowingEvent() throws Exception {
		Long firstEventId = createCommittedEvent(ClientService.FARM);
		Long secondEventId = createCommittedEvent(ClientService.INSURANCE);

		assertThat(firstEventId).isLessThan(secondEventId);

		FinancialState before = financialState();

		// 배치당 한 건만 처리하여 다음 실행으로 넘어가는지도 확인한다.
		OutboxRelay relay = new OutboxRelay(publisher, 1);
		ExecutorService worker = Executors.newSingleThreadExecutor();

		Future<?> firstRun = worker.submit(relay::relay);

		try {
			assertThat(HEADERS_SENT.await(5, TimeUnit.SECONDS)).as("첫 콜백이 헤더와 일부 본문을 전송해야 한다").isTrue();

			firstRun.get(8, TimeUnit.SECONDS);

			OutboxEvent failed = events.findById(firstEventId).orElseThrow();

			assertThat(failed.getStatus()).isEqualTo(OutboxEvent.Status.FAILED);
			assertThat(failed.getLastErrorCode()).isEqualTo("CALLBACK_TIMEOUT");
			assertThat(failed.getAttemptCount()).isEqualTo(1);
			assertThat(failed.getNextAttemptAt()).isAfter(failed.getOccurredAt());
			assertThat(failed.getLockToken()).isNull();
			assertThat(failed.getLockedUntil()).isNull();

			assertThat(notifications.count()).isEqualTo(2L);

			assertThat(events.findById(secondEventId).orElseThrow().getStatus()).isEqualTo(OutboxEvent.Status.PENDING);

			// 첫 응답 본문을 종료하지 않아도 다음 실행이 가능해야 한다.
			assertThat(RELEASE_RESPONSE.getCount()).isEqualTo(1L);

			Future<?> secondRun = worker.submit(relay::relay);

			try {
				secondRun.get(8, TimeUnit.SECONDS);
			} finally {
				secondRun.cancel(true);
			}

			OutboxEvent published = events.findById(secondEventId).orElseThrow();

			assertThat(published.getStatus()).isEqualTo(OutboxEvent.Status.PUBLISHED);
			assertThat(published.getAttemptCount()).isEqualTo(1);
			assertThat(published.getPublishedAt()).isNotNull();
			assertThat(published.getLastErrorCode()).isNull();
			assertThat(published.getLockToken()).isNull();
			assertThat(published.getLockedUntil()).isNull();

			assertThat(events.findById(firstEventId).orElseThrow().getStatus()).isEqualTo(OutboxEvent.Status.FAILED);

			assertThat(CALLBACK_PATHS).containsExactly("/stalled", "/normal");

			assertThat(notifications.count()).isEqualTo(4L);
			assertThat(financialState()).isEqualTo(before);
		} finally {
			firstRun.cancel(true);
			RELEASE_RESPONSE.countDown();
			worker.shutdownNow();
			worker.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private Long createCommittedEvent(ClientService serviceCode) {
		TransactionTemplate template = new TransactionTemplate(transactionManager);

		return Objects.requireNonNull(template.execute(status -> {
			LocalDateTime completedAt = nowUtc();

			BankTransaction transaction = BankTransaction.requestOneWonVerification(serviceCode,
				UUID.randomUUID().toString(), sourceAccountId, destinationAccountId, "원뱅킹000123", completedAt);

			transaction = transactions.saveAndFlush(transaction);

			BankAccount source = accounts.findById(sourceAccountId).orElseThrow();
			BankAccount destination = accounts.findById(destinationAccountId).orElseThrow();

			source.debit(1L);
			destination.credit(1L);

			transaction.succeed(completedAt);
			transactions.saveAndFlush(transaction);

			entries.saveAllAndFlush(
				List.of(BankEntry.debit(transaction, completedAt), BankEntry.credit(transaction, completedAt)));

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

	private static String callbackUrl(String path) {
		return "http://127.0.0.1:" + CALLBACK_SERVER.getAddress().getPort() + path;
	}

	private static HttpServer startCallbackServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

			server.setExecutor(CALLBACK_EXECUTOR);
			server.createContext("/", OutboxCallbackTimeoutIntegrationTest::receive);
			server.start();

			return server;
		} catch (IOException exception) {
			throw new ExceptionInInitializerError(exception);
		}
	}

	private static void receive(HttpExchange exchange) throws IOException {
		try {
			exchange.getRequestBody().readAllBytes();

			String path = exchange.getRequestURI().getPath();
			CALLBACK_PATHS.add(path);

			if ("/stalled".equals(path)) {
				exchange.sendResponseHeaders(200, 0);
				exchange.getResponseBody().write("unfinished".getBytes(StandardCharsets.UTF_8));
				exchange.getResponseBody().flush();

				HEADERS_SENT.countDown();

				// 테스트가 해제할 때까지 응답 본문을 완료하지 않는다.
				RELEASE_RESPONSE.await();
			} else {
				exchange.sendResponseHeaders(204, -1);
			}
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		} finally {
			exchange.close();
		}
	}

	private record FinancialState(long sourceBalance, long destinationBalance, JsonNode transactions, JsonNode entries,
								  JsonNode idempotencyRequests) {
	}
}