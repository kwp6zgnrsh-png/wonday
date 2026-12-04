package com.wonday.wonbankapi.outbox;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.IllegalTransactionStateException;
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
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.notification.dto.BankNotificationDelivery;
import com.wonday.wonbankapi.notification.entity.BankNotification;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;
import com.wonday.wonbankapi.notification.service.BankNotificationDeliveryQueryService;
import com.wonday.wonbankapi.notification.sse.BankNotificationSseRegistry;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.outbox.service.OutboxPublisher;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DisplayName("outbox DB·HTTP·SSE 발행 통합 테스트")
class OutboxPublisherIntegrationTest {

	private static final String RECEIVER_LOGIN = "relayrecv";
	private static final String PASSWORD = "TestPassword123!";
	private static final String FARM_TOKEN = "relay-farm-callback-token";
	private static final String INSURANCE_TOKEN = "relay-insurance-callback-token";

	private static final AtomicInteger CALLBACK_STATUS = new AtomicInteger(204);

	private static final ConcurrentLinkedQueue<ReceivedCallback> CALLBACKS = new ConcurrentLinkedQueue<>();

	private static final Set<String> RECEIVED_EVENT_REFS = ConcurrentHashMap.newKeySet();

	private static final AtomicReference<LongSupplier> NOTIFICATION_COUNT = new AtomicReference<>(() -> 0L);

	private static final ExecutorService CALLBACK_EXECUTOR = Executors.newCachedThreadPool();

	private static final HttpServer CALLBACK_SERVER = startCallbackServer();

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_outbox_publisher_test");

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

		properties.add("wonbank.outbox.callback.farm-url", () -> callbackUrl("/farm"));
		properties.add("wonbank.outbox.callback.farm-token", () -> FARM_TOKEN);
		properties.add("wonbank.outbox.callback.insurance-url", () -> callbackUrl("/insurance"));
		properties.add("wonbank.outbox.callback.insurance-token", () -> INSURANCE_TOKEN);
	}

	@LocalServerPort
	private int port;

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
	private BankNotificationDeliveryQueryService deliveryQueryService;

	@Autowired
	private BankNotificationSseRegistry registry;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private Clock clock;

	@Autowired
	@Qualifier("notificationSseExecutor")
	private ThreadPoolTaskExecutor sseExecutor;

	@PersistenceContext
	private EntityManager entityManager;

	@MockitoSpyBean
	private BankNotificationRepository notifications;

	private Long senderCustomerId;
	private Long receiverCustomerId;
	private Long senderAccountId;
	private Long receiverAccountId;
	private Long verificationAccountId;

	@BeforeEach
	void setUp() {
		CALLBACK_STATUS.set(204);
		CALLBACKS.clear();
		RECEIVED_EVENT_REFS.clear();
		NOTIFICATION_COUNT.set(notifications::count);

		notifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer sender = createIndividual("relaysend");
		BankCustomer receiver = createIndividual(RECEIVER_LOGIN);

		senderCustomerId = sender.getId();
		receiverCustomerId = receiver.getId();

		BankAccount senderAccount = personalAccount(senderCustomerId, "1002000000001");

		// 테스트 전용 초기 잔액이다.
		senderAccount.credit(10_000L);
		senderAccountId = accounts.saveAndFlush(senderAccount).getId();

		receiverAccountId = accounts.saveAndFlush(personalAccount(receiverCustomerId, "1002000000002")).getId();

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("relayins", passwordEncoder.encode(PASSWORD), "통지 테스트 보험사",
				"0212345678", nowUtc().minusDays(1)));

		String verificationNumber = "1005000000001";

		BankAccount verification = BankAccount.openInsurerVerificationAccount(insurer, "020",
			crypto.encrypt("020", verificationNumber), crypto.fingerprint("020", verificationNumber), "0001",
			nowUtc().minusDays(1));

		verification.credit(100L);
		verificationAccountId = accounts.saveAndFlush(verification).getId();
	}

	@AfterEach
	void tearDown() {
		try {
			await().pollInterval(Duration.ofMillis(10))
				.atMost(Duration.ofSeconds(10))
				.until(() -> sseExecutor.getActiveCount() == 0 && sseExecutor.getThreadPoolExecutor()
					.getQueue()
					.isEmpty());
		} finally {
			registry.closeCustomer(senderCustomerId);
			registry.closeCustomer(receiverCustomerId);
		}
	}

	@AfterAll
	static void stopCallbackServer() throws InterruptedException {
		CALLBACK_SERVER.stop(0);
		CALLBACK_EXECUTOR.shutdownNow();
		CALLBACK_EXECUTOR.awaitTermination(5, TimeUnit.SECONDS);
	}

	@ParameterizedTest
	@EnumSource(DeliveryKind.class)
	@DisplayName("알림 저장 후 실제 SSE를 전달하고 필요한 외부 통지를 마친 뒤 발행 완료한다")
	void publishesCommittedNotificationThroughRealHttpAndSse(DeliveryKind kind) throws Exception {
		Long eventId = createCommittedEvent(kind);
		FinancialState before = financialState();

		OutboxEvent original = events.findById(eventId).orElseThrow();

		try (ReceiverBrowser browser = new ReceiverBrowser()) {
			browser.login();

			try (ReceiverStream stream = browser.subscribe()) {
				assertThat(stream.status()).isEqualTo(200);
				assertThat(stream.nextFrame().name()).isEqualTo("ready");

				assertThat(publisher.publishNext()).isTrue();

				StreamFrame signal = stream.nextFrame();

				BankNotification storedNotification = notifications.findAll()
					.stream()
					.filter(notification -> notification.getCustomerId().equals(receiverCustomerId))
					.findFirst()
					.orElseThrow();

				assertThat(signal.name()).isEqualTo("notification");
				assertThat(signal.id()).isEqualTo(storedNotification.getNotificationRef());

				JsonNode signalBody = objectMapper.readTree(signal.data());

				assertThat(signalBody.path("notificationRef").asText()).isEqualTo(
					storedNotification.getNotificationRef());
				assertThat(signalBody.size()).isEqualTo(1);
			}
		}

		long expectedNotifications = kind == DeliveryKind.MOCK_FUNDING ? 1L : 2L;

		assertThat(notifications.count()).isEqualTo(expectedNotifications);

		OutboxEvent published = events.findById(eventId).orElseThrow();

		assertThat(published.getStatus()).isEqualTo(OutboxEvent.Status.PUBLISHED);
		assertThat(published.getAttemptCount()).isEqualTo(1);
		assertThat(published.getPublishedAt()).isNotNull();
		assertThat(published.getLockToken()).isNull();
		assertThat(published.getLockedUntil()).isNull();
		assertThat(published.getEventRef()).isEqualTo(original.getEventRef());
		assertThat(published.getPayload()).isEqualTo(original.getPayload());

		if (kind == DeliveryKind.FARM_ONE_WON || kind == DeliveryKind.INSURANCE_ONE_WON) {
			assertThat(CALLBACKS).hasSize(1);

			ReceivedCallback received = CALLBACKS.element();

			boolean farm = kind == DeliveryKind.FARM_ONE_WON;

			assertThat(received.path()).isEqualTo(farm ? "/farm" : "/insurance");

			assertThat(received.authorization()).isEqualTo("Bearer " + (farm ? FARM_TOKEN : INSURANCE_TOKEN));

			assertThat(received.eventRef()).isEqualTo(original.getEventRef());
			assertThat(received.body()).isEqualTo(original.getPayload());

			// 외부 요청을 받는 다른 스레드에서도 알림이 조회돼야 한다.
			assertThat(received.notificationCountAtReceipt()).isEqualTo(expectedNotifications);

			assertThat(received.body()).doesNotContain("원뱅킹000123", "depositorName", "codeHmac");
		} else {
			assertThat(CALLBACKS).isEmpty();
		}

		assertThat(financialState()).isEqualTo(before);
		assertThat(publisher.publishNext()).isFalse();
	}

	@Test
	@DisplayName("외부 수신 후 실패 응답이 발생해도 거래와 알림을 유지하고 같은 이벤트로 재전송한다")
	void retriesSameEventWithoutDuplicatingMoneyOrNotifications() {
		Long eventId = createCommittedEvent(DeliveryKind.FARM_ONE_WON);
		FinancialState before = financialState();

		CALLBACK_STATUS.set(503);

		assertThat(publisher.publishNext()).isTrue();

		OutboxEvent failed = events.findById(eventId).orElseThrow();

		assertThat(failed.getStatus()).isEqualTo(OutboxEvent.Status.FAILED);
		assertThat(failed.getLastErrorCode()).isEqualTo("CALLBACK_HTTP_503");
		assertThat(notifications.count()).isEqualTo(2L);
		assertThat(financialState()).isEqualTo(before);

		List<String> originalNotificationRefs = notificationRefs();

		assertThat(CALLBACKS).hasSize(1);
		assertThat(publisher.publishNext()).isFalse();

		CALLBACK_STATUS.set(204);
		makeRetryDue(eventId);

		assertThat(publisher.publishNext()).isTrue();

		OutboxEvent published = events.findById(eventId).orElseThrow();

		assertThat(published.getStatus()).isEqualTo(OutboxEvent.Status.PUBLISHED);
		assertThat(published.getAttemptCount()).isEqualTo(2);
		assertThat(published.getLastErrorCode()).isNull();

		assertThat(notificationRefs()).containsExactlyElementsOf(originalNotificationRefs);

		List<ReceivedCallback> callbacks = List.copyOf(CALLBACKS);

		assertThat(callbacks).hasSize(2);
		assertThat(callbacks.get(0).eventRef()).isEqualTo(callbacks.get(1).eventRef());
		assertThat(callbacks.get(0).body()).isEqualTo(callbacks.get(1).body());

		// 테스트 수신 서버는 같은 eventRef를 한 건으로 구분한다.
		assertThat(RECEIVED_EVENT_REFS).hasSize(1);
		assertThat(financialState()).isEqualTo(before);
	}

	@Test
	@DisplayName("알림 저장 실패 시 외부 통지를 보내지 않고 거래를 유지한 채 재시도를 예약한다")
	void notificationFailureDoesNotReverseCommittedTransaction() {
		Long eventId = createCommittedEvent(DeliveryKind.FARM_ONE_WON);
		FinancialState before = financialState();

		doThrow(new IllegalStateException("테스트 알림 저장 실패")).when(notifications).saveAllAndFlush(anyList());

		assertThat(publisher.publishNext()).isTrue();

		OutboxEvent failed = events.findById(eventId).orElseThrow();

		assertThat(failed.getStatus()).isEqualTo(OutboxEvent.Status.FAILED);
		assertThat(failed.getLastErrorCode()).isEqualTo("OUTBOX_PROCESSING_FAILED");

		assertThat(notifications.count()).isZero();
		assertThat(CALLBACKS).isEmpty();
		assertThat(financialState()).isEqualTo(before);
	}

	@Test
	@DisplayName("SSE에 접속하지 않은 고객도 알림을 저장하고 발행을 완료한다")
	void publishesWithoutConnectedFrontend() {
		Long eventId = createCommittedEvent(DeliveryKind.TRANSFER);
		FinancialState before = financialState();

		assertThat(registry.connectedCustomerIds()).isEmpty();

		assertThat(publisher.publishNext()).isTrue();

		assertThat(notifications.count()).isEqualTo(2L);
		assertThat(events.findById(eventId).orElseThrow().getStatus()).isEqualTo(OutboxEvent.Status.PUBLISHED);
		assertThat(CALLBACKS).isEmpty();
		assertThat(financialState()).isEqualTo(before);
	}

	@Test
	@DisplayName("이미 완료된 거래의 알림은 보관하지만 정지 고객은 SSE 전송 대상에서 제외한다")
	void excludesInactiveCustomerFromDeliveryTargets() {
		Long eventId = createCommittedEvent(DeliveryKind.TRANSFER);

		BankCustomer receiver = customers.findById(receiverCustomerId).orElseThrow();

		ReflectionTestUtils.setField(receiver, "status", CustomerStatus.SUSPENDED);
		customers.saveAndFlush(receiver);

		assertThat(publisher.publishNext()).isTrue();

		assertThat(notifications.count()).isEqualTo(2L);

		List<BankNotificationDelivery> targets = deliveryQueryService.findForEvent(eventId);

		assertThat(targets).extracting(BankNotificationDelivery::customerId).containsExactly(senderCustomerId);
	}

	@Test
	@DisplayName("기존 DB 트랜잭션 안에서 발행을 호출하면 선점 전에 거절한다")
	void rejectsPublishingInsideDatabaseTransaction() {
		Long eventId = createCommittedEvent(DeliveryKind.TRANSFER);
		FinancialState before = financialState();

		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> publisher.publishNext())).isInstanceOf(
			IllegalTransactionStateException.class);

		assertThat(events.findById(eventId).orElseThrow().getStatus()).isEqualTo(OutboxEvent.Status.PENDING);

		assertThat(notifications.count()).isZero();
		assertThat(CALLBACKS).isEmpty();
		assertThat(financialState()).isEqualTo(before);
	}

	private Long createCommittedEvent(DeliveryKind kind) {
		TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

		return Objects.requireNonNull(transactionTemplate.execute(status -> {
			BankAccount receiver = accounts.findById(receiverAccountId).orElseThrow();

			LocalDateTime completedAt = nowUtc();
			String businessRef = UUID.randomUUID().toString();

			BankTransaction transaction = switch (kind) {
				case TRANSFER ->
					BankTransaction.requestTransfer(businessRef, senderAccountId, receiverAccountId, 1_000L, "테스트 송금인",
						completedAt);

				case MOCK_FUNDING ->
					BankTransaction.requestMockFunding(businessRef, receiverAccountId, 1_000L, completedAt);

				case FARM_ONE_WON, INSURANCE_ONE_WON -> BankTransaction.requestOneWonVerification(
					kind == DeliveryKind.FARM_ONE_WON ? ClientService.FARM : ClientService.INSURANCE, businessRef,
					verificationAccountId, receiverAccountId, "원뱅킹000123", completedAt);
			};

			transaction = transactions.saveAndFlush(transaction);

			if (transaction.getSourceAccountId() != null) {
				BankAccount source = accounts.findById(transaction.getSourceAccountId()).orElseThrow();

				source.debit(transaction.getAmount());
			}

			receiver.credit(transaction.getAmount());
			transaction.succeed(completedAt);
			transactions.saveAndFlush(transaction);

			if (kind == DeliveryKind.MOCK_FUNDING) {
				entries.saveAndFlush(BankEntry.credit(transaction, completedAt));
			} else {
				entries.saveAllAndFlush(
					List.of(BankEntry.debit(transaction, completedAt), BankEntry.credit(transaction, completedAt)));
			}

			return outboxService.recordSucceeded(transaction).getId();
		}));
	}

	private void makeRetryDue(Long eventId) {
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		transaction.executeWithoutResult(status -> {
			// 대기 시간 경계는 Lease 통합 테스트에서 검증한다.
			// 여기서는 재시도 가능 시각만 현재로 당긴다.
			int updated = entityManager.createQuery("""
					update OutboxEvent event
					set event.nextAttemptAt = :now
					where event.id = :eventId
					  and event.status = :status
					""")
				.setParameter("now", nowUtc())
				.setParameter("eventId", eventId)
				.setParameter("status", OutboxEvent.Status.FAILED)
				.executeUpdate();

			assertThat(updated).isEqualTo(1);
		});
	}

	private FinancialState financialState() {
		BankTransaction transaction = transactions.findAll().getFirst();

		List<Long> amounts = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId())
			.stream()
			.map(BankEntry::getAmountSigned)
			.toList();

		return new FinancialState(accounts.findById(senderAccountId).orElseThrow().getBalance(),
			accounts.findById(receiverAccountId).orElseThrow().getBalance(),
			accounts.findById(verificationAccountId).orElseThrow().getBalance(), transactions.count(), entries.count(),
			requests.count(), transaction.getTransactionRef(), transaction.getStatus(), amounts);
	}

	private List<String> notificationRefs() {
		return notifications.findAll().stream().map(BankNotification::getNotificationRef).sorted().toList();
	}

	private BankCustomer createIndividual(String loginId) {
		return customers.saveAndFlush(
			new BankCustomer(loginId, passwordEncoder.encode(PASSWORD), "발행 테스트 고객", "01012345678",
				NationalityType.DOMESTIC, nowUtc().minusDays(1)));
	}

	private BankAccount personalAccount(Long customerId, String number) {
		return BankAccount.openCustomerAccount(customerId, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private URI uri(String path) {
		return URI.create("http://127.0.0.1:" + port + path);
	}

	private static String callbackUrl(String path) {
		return "http://127.0.0.1:" + CALLBACK_SERVER.getAddress().getPort() + path;
	}

	private static HttpServer startCallbackServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

			server.setExecutor(CALLBACK_EXECUTOR);
			server.createContext("/", OutboxPublisherIntegrationTest::receive);
			server.start();

			return server;
		} catch (IOException exception) {
			throw new ExceptionInInitializerError(exception);
		}
	}

	private static void receive(HttpExchange exchange) throws IOException {
		try {
			String eventRef = exchange.getRequestHeaders().getFirst("Idempotency-Key");

			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

			CALLBACKS.add(new ReceivedCallback(exchange.getRequestURI().getPath(),
				exchange.getRequestHeaders().getFirst("Authorization"), eventRef, body,
				NOTIFICATION_COUNT.get().getAsLong()));

			if (eventRef != null) {
				RECEIVED_EVENT_REFS.add(eventRef);
			}

			exchange.sendResponseHeaders(CALLBACK_STATUS.get(), -1);
		} finally {
			exchange.close();
		}
	}

	private final class ReceiverBrowser implements AutoCloseable {

		private final HttpClient client;

		private ReceiverBrowser() {
			client = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
				.connectTimeout(Duration.ofSeconds(5))
				.build();
		}

		private void login() throws Exception {
			HttpResponse<String> csrf = client.send(
				HttpRequest.newBuilder(uri("/api/auth/csrf")).timeout(Duration.ofSeconds(10)).GET().build(),
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

			assertThat(csrf.statusCode()).isEqualTo(200);

			JsonNode token = objectMapper.readTree(csrf.body());

			HttpResponse<String> login = client.send(HttpRequest.newBuilder(uri("/api/auth/login"))
				.timeout(Duration.ofSeconds(10))
				.header(token.path("headerName").asText(), token.path("token").asText())
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(
					objectMapper.writeValueAsString(Map.of("loginId", RECEIVER_LOGIN, "password", PASSWORD)),
					StandardCharsets.UTF_8))
				.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

			assertThat(login.statusCode()).isEqualTo(204);
		}

		private ReceiverStream subscribe() throws Exception {
			HttpResponse<InputStream> response = client.send(HttpRequest.newBuilder(uri("/api/notifications/stream"))
				.timeout(Duration.ofSeconds(10))
				.header("Accept", "text/event-stream")
				.GET()
				.build(), HttpResponse.BodyHandlers.ofInputStream());

			return new ReceiverStream(response);
		}

		@Override
		public void close() {
			client.close();
		}
	}

	private static final class ReceiverStream implements AutoCloseable {

		private final HttpResponse<InputStream> response;
		private final BufferedReader reader;
		private final ExecutorService executor = Executors.newSingleThreadExecutor();

		private ReceiverStream(HttpResponse<InputStream> response) {
			this.response = response;
			this.reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8));
		}

		private int status() {
			return response.statusCode();
		}

		private StreamFrame nextFrame() throws Exception {
			Future<StreamFrame> result = executor.submit(() -> {
				String name = "";
				String id = "";
				StringBuilder data = new StringBuilder();
				boolean hasLine = false;

				String line;

				while ((line = reader.readLine()) != null) {
					if (line.isEmpty()) {
						if (hasLine) {
							return new StreamFrame(name, id, data.toString());
						}
						continue;
					}

					hasLine = true;

					if (line.startsWith("event:")) {
						name = line.substring(6).stripLeading();
					} else if (line.startsWith("id:")) {
						id = line.substring(3).stripLeading();
					} else if (line.startsWith("data:")) {
						if (!data.isEmpty()) {
							data.append('\n');
						}
						data.append(line.substring(5).stripLeading());
					}
				}

				throw new IOException("SSE 프레임 수신 전에 연결이 종료됐습니다.");
			});

			return result.get(5, TimeUnit.SECONDS);
		}

		@Override
		public void close() {
			try {
				response.body().close();
			} catch (IOException exception) {
				// 테스트 종료 중 이미 끊어진 연결의 정리 오류는 무시한다.
			} finally {
				executor.shutdownNow();
			}
		}
	}

	private enum DeliveryKind {
		TRANSFER, MOCK_FUNDING, FARM_ONE_WON, INSURANCE_ONE_WON
	}

	private record StreamFrame(String name, String id, String data) {
	}

	private record ReceivedCallback(String path, String authorization, String eventRef, String body,
									long notificationCountAtReceipt) {
		@Override
		public String toString() {
			return "ReceivedCallback[path=" + path + ", eventRef=" + eventRef + "]";
		}
	}

	private record FinancialState(long senderBalance, long receiverBalance, long verificationBalance,
								  long transactionCount, long entryCount, long idempotencyCount, String transactionRef,
								  BankTransaction.Status transactionStatus, List<Long> entryAmounts) {
	}
}