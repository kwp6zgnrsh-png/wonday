package com.wonday.wonbankapi.transfer;

import static org.assertj.core.api.Assertions.*;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DisplayName("개인 이체 결과 조회 실제 HTTP 통합 테스트")
class TransferQueryIntegrationTest {

	private static final String URL = "/api/transfers";
	private static final String PASSWORD = "TestPassword123!";

	private static final String SENDER_LOGIN = "querysender";
	private static final String RECEIVER_LOGIN = "queryrecv";
	private static final String OTHER_LOGIN = "queryother";

	private static final String TRANSFER_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String DESTINATION_NUMBER = "1002987654321";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_transfer_query_test");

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
	}

	@LocalServerPort
	private int port;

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
	private OutboxEventRepository events;

	@Autowired
	private BankNotificationRepository notifications;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private Clock clock;

	private final List<BrowserSession> browsers = new ArrayList<>();

	private Long senderCustomerId;
	private Long sourceAccountId;
	private Long destinationAccountId;
	private String sourceAccountRef;

	@BeforeEach
	void setUp() {
		notifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer sender = createCustomer(SENDER_LOGIN);
		BankCustomer receiver = createCustomer(RECEIVER_LOGIN);
		createCustomer(OTHER_LOGIN);

		senderCustomerId = sender.getId();

		BankAccount source = createAccount(sender.getId(), "1002123456789");

		// 테스트 전용 초기 잔액이다.
		source.credit(5_000L);
		source = accounts.saveAndFlush(source);

		BankAccount destination = createAccount(receiver.getId(), DESTINATION_NUMBER);

		destination.credit(200L);
		destination = accounts.saveAndFlush(destination);

		sourceAccountId = source.getId();
		sourceAccountRef = source.getAccountRef();
		destinationAccountId = destination.getId();
	}

	@AfterEach
	void tearDown() {
		for (BrowserSession browser : browsers) {
			browser.close();
		}
	}

	@Test
	@DisplayName("실제 이체 POST 후 같은 transferRef로 본인 거래 결과를 조회한다")
	void queriesSuccessfulTransfer() throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);

		HttpResponse<String> posted = sender.transfer(1_000L);
		assertThat(posted.statusCode()).isEqualTo(200);

		JsonNode postBody = objectMapper.readTree(posted.body());
		DatabaseState before = databaseState();

		// 조회 GET에는 CSRF 헤더를 전달하지 않는다.
		HttpResponse<String> queried = sender.query(TRANSFER_REF, "application/json");

		assertThat(queried.statusCode()).isEqualTo(200);
		assertNoStore(queried);

		JsonNode result = objectMapper.readTree(queried.body());

		assertThat(result.path("transferRef").asText()).isEqualTo(TRANSFER_REF);
		assertThat(result.path("transactionRef").asText()).isEqualTo(postBody.path("transactionRef").asText());
		assertThat(result.path("sourceAccountRef").asText()).isEqualTo(sourceAccountRef);
		assertThat(result.path("destinationBankCode").asText()).isEqualTo("020");
		assertThat(result.path("destinationLastFour").asText()).isEqualTo("4321");
		assertThat(result.path("amount").asLong()).isEqualTo(1_000L);
		assertThat(result.path("currency").asText()).isEqualTo("KRW");
		assertThat(result.path("status").asText()).isEqualTo("SUCCEEDED");

		assertThat(result.has("destinationAccountNumber")).isFalse();
		assertThat(result.has("destinationAccountRef")).isFalse();
		assertThat(result.has("destinationCustomerId")).isFalse();

		OffsetDateTime requestedAt = OffsetDateTime.parse(result.path("requestedAt").asText());

		OffsetDateTime completedAt = OffsetDateTime.parse(result.path("completedAt").asText());

		assertThat(requestedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(completedAt.toInstant()).isEqualTo(
			OffsetDateTime.parse(postBody.path("completedAt").asText()).toInstant());

		assertThat(databaseState()).isEqualTo(before);
	}

	@Test
	@DisplayName("조회와 같은 POST 재시도를 반복해도 잔액·거래·원장·멱등성·이벤트를 변경하지 않는다")
	void repeatedQueryAndPostReplayAreReadOnly() throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);

		HttpResponse<String> first = sender.transfer(1_000L);
		assertThat(first.statusCode()).isEqualTo(200);

		DatabaseState before = databaseState();

		JsonNode firstQuery = null;

		for (int index = 0; index < 3; index++) {
			HttpResponse<String> response = sender.query(TRANSFER_REF, "application/json");

			assertThat(response.statusCode()).isEqualTo(200);

			JsonNode body = objectMapper.readTree(response.body());

			if (firstQuery == null) {
				firstQuery = body;
			} else {
				assertThat(body).isEqualTo(firstQuery);
			}
		}

		HttpResponse<String> replay = sender.transfer(1_000L);

		assertThat(replay.statusCode()).isEqualTo(200);
		assertThat(objectMapper.readTree(replay.body())).isEqualTo(objectMapper.readTree(first.body()));

		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = {RECEIVER_LOGIN, OTHER_LOGIN})
	@DisplayName("수취인과 제3자는 해당 이체를 조회할 수 없고 없는 거래와 같은 404를 받는다")
	void hidesTransferFromOtherCustomers(String loginId) throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);
		assertThat(sender.transfer(1_000L).statusCode()).isEqualTo(200);

		BrowserSession other = login(loginId);
		DatabaseState before = databaseState();

		HttpResponse<String> foreign = other.query(TRANSFER_REF, "application/json");

		HttpResponse<String> missing = other.query(UUID.randomUUID().toString(), "application/json");

		assertThat(foreign.statusCode()).isEqualTo(404);
		assertThat(missing.statusCode()).isEqualTo(404);

		assertThat(objectMapper.readTree(foreign.body())).isEqualTo(objectMapper.readTree(missing.body()));

		assertThat(objectMapper.readTree(foreign.body()).path("code").asText()).isEqualTo("TRANSFER_NOT_FOUND");

		assertNoStore(foreign);
		assertThat(databaseState()).isEqualTo(before);
	}

	@Test
	@DisplayName("비로그인 요청과 로그아웃 후 기존 쿠키의 조회는 401로 거절한다")
	void rejectsAnonymousAndLoggedOutRequests() throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);
		assertThat(sender.transfer(1_000L).statusCode()).isEqualTo(200);

		DatabaseState before = databaseState();

		BrowserSession anonymous = browser();

		assertThat(anonymous.query(TRANSFER_REF, "application/json").statusCode()).isEqualTo(401);

		assertThat(sender.logout().statusCode()).isEqualTo(204);

		assertThat(sender.query(TRANSFER_REF, "application/json").statusCode()).isEqualTo(401);

		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("로그인 후 정지·탈퇴한 고객은 기존 세션으로 결과를 조회할 수 없다")
	void rejectsInactiveCustomer(CustomerStatus status) throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);
		assertThat(sender.transfer(1_000L).statusCode()).isEqualTo(200);

		BankCustomer customer = customers.findById(senderCustomerId).orElseThrow();

		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		DatabaseState before = databaseState();

		HttpResponse<String> response = sender.query(TRANSFER_REF, "application/json");

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(objectMapper.readTree(response.body()).path("code").asText()).isEqualTo("ACCESS_DENIED");

		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("개인 고객이 아닌 상태로 바뀌면 기존 세션의 개인 이체 조회를 거절한다")
	void rejectsNonIndividualCustomer(CustomerType type) throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);
		assertThat(sender.transfer(1_000L).statusCode()).isEqualTo(200);

		BankCustomer customer = customers.findById(senderCustomerId).orElseThrow();

		ReflectionTestUtils.setField(customer, "customerType", type);
		customers.saveAndFlush(customer);

		HttpResponse<String> response = sender.query(TRANSFER_REF, "application/json");

		assertThat(response.statusCode()).isEqualTo(403);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("고객이 활성이면 출금 계좌가 정지·해지돼도 과거 이체 결과를 조회한다")
	void allowsHistoryForInactiveSourceAccount(AccountStatus status) throws Exception {

		BrowserSession sender = login(SENDER_LOGIN);

		// 계좌 해지의 잔액 0 제약도 만족하도록 전액 이체한다.
		assertThat(sender.transfer(5_000L).statusCode()).isEqualTo(200);

		BankAccount source = accounts.findById(sourceAccountId).orElseThrow();

		ReflectionTestUtils.setField(source, "status", status);

		if (status == AccountStatus.CLOSED) {
			ReflectionTestUtils.setField(source, "closedAt", nowUtc());
		}

		accounts.saveAndFlush(source);

		DatabaseState before = databaseState();

		HttpResponse<String> response = sender.query(TRANSFER_REF, "application/json");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(objectMapper.readTree(response.body()).path("status").asText()).isEqualTo("SUCCEEDED");

		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = {"invalid", "1-1-1-1-1", "aaaaaaaabbbb4ccc8dddeeeeeeeeeeee",
		" aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee "})
	@DisplayName("잘못된 UUID는 실제 HTTP 요청에서도 400으로 거절한다")
	void rejectsMalformedReference(String reference) throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);

		DatabaseState before = databaseState();

		HttpResponse<String> response = sender.query(reference, "application/json");

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(objectMapper.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_REQUEST");

		assertNoStore(response);
		assertThat(databaseState()).isEqualTo(before);
	}

	@Test
	@DisplayName("대문자 transferRef로 조회해도 원래 소문자 참조값의 거래를 반환한다")
	void acceptsUppercaseReference() throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);
		assertThat(sender.transfer(1_000L).statusCode()).isEqualTo(200);

		HttpResponse<String> response = sender.query(TRANSFER_REF.toUpperCase(Locale.ROOT), "application/json");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(objectMapper.readTree(response.body()).path("transferRef").asText()).isEqualTo(TRANSFER_REF);
	}

	@Test
	@DisplayName("잔액 부족으로 롤백된 이체는 조회 기록을 새로 만들지 않고 404를 반환한다")
	void rolledBackTransferHasNoQueryableRecord() throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);

		assertThat(sender.transfer(6_000L).statusCode()).isEqualTo(409);

		assertThat(transactions.count()).isZero();
		assertThat(entries.count()).isZero();
		assertThat(requests.count()).isZero();
		assertThat(events.count()).isZero();

		DatabaseState before = databaseState();

		HttpResponse<String> response = sender.query(TRANSFER_REF, "application/json");

		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("미지원 Accept는 거래 존재 여부와 무관하게 실제 서버에서 406을 반환한다")
	void unsupportedAcceptReturns406(boolean existing) throws Exception {
		BrowserSession sender = login(SENDER_LOGIN);

		if (existing) {
			assertThat(sender.transfer(1_000L).statusCode()).isEqualTo(200);
		}

		DatabaseState before = databaseState();

		HttpResponse<String> response = sender.query(TRANSFER_REF, "application/xml");

		assertThat(response.statusCode()).isEqualTo(406);
		assertThat(response.body()).isEmpty();
		assertNoStore(response);

		assertThat(databaseState()).isEqualTo(before);
	}

	private DatabaseState databaseState() {
		BankAccount source = accounts.findById(sourceAccountId).orElseThrow();

		BankAccount destination = accounts.findById(destinationAccountId).orElseThrow();

		Sort order = Sort.by("id");

		return new DatabaseState(source.getBalance(), destination.getBalance(), accountVersion(source),
			accountVersion(destination), objectMapper.valueToTree(transactions.findAll(order)),
			objectMapper.valueToTree(entries.findAll(order)), objectMapper.valueToTree(requests.findAll(order)),
			objectMapper.valueToTree(events.findAll(order)), notifications.count());
	}

	private long accountVersion(BankAccount account) {
		Long version = (Long)ReflectionTestUtils.getField(account, "version");

		if (version == null) {
			throw new IllegalStateException("계좌 버전 필드를 읽을 수 없습니다.");
		}

		return version;
	}

	private BankCustomer createCustomer(String loginId) {
		return customers.saveAndFlush(
			new BankCustomer(loginId, passwordEncoder.encode(PASSWORD), "이체 조회 테스트 고객", "01012345678",
				NationalityType.DOMESTIC, nowUtc().minusDays(1)));
	}

	private BankAccount createAccount(Long customerId, String number) {
		return BankAccount.openCustomerAccount(customerId, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private BrowserSession browser() {
		BrowserSession browser = new BrowserSession();
		browsers.add(browser);
		return browser;
	}

	private BrowserSession login(String loginId) throws Exception {
		BrowserSession browser = browser();
		browser.login(loginId);
		return browser;
	}

	private URI uri(String path) {
		return URI.create("http://127.0.0.1:" + port + path);
	}

	private void assertNoStore(HttpResponse<?> response) {
		assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
	}

	private final class BrowserSession implements AutoCloseable {

		private final HttpClient client;
		private String csrfHeader;
		private String csrfToken;

		private BrowserSession() {
			client = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
				.connectTimeout(Duration.ofSeconds(5))
				.followRedirects(HttpClient.Redirect.NEVER)
				.build();
		}

		private void login(String loginId) throws Exception {
			refreshCsrf();

			HttpResponse<String> response = post("/api/auth/login",
				objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", PASSWORD)));

			assertThat(response.statusCode()).isEqualTo(204);

			refreshCsrf();
		}

		private void refreshCsrf() throws Exception {
			HttpResponse<String> response = client.send(
				HttpRequest.newBuilder(uri("/api/auth/csrf")).timeout(Duration.ofSeconds(10)).GET().build(),
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

			assertThat(response.statusCode()).isEqualTo(200);

			JsonNode body = objectMapper.readTree(response.body());

			csrfHeader = body.path("headerName").asText();
			csrfToken = body.path("token").asText();
		}

		private HttpResponse<String> transfer(long amount) throws Exception {
			return post(URL, objectMapper.writeValueAsString(
				Map.of("transferRef", TRANSFER_REF, "sourceAccountRef", sourceAccountRef, "destinationBankCode", "020",
					"destinationAccountNumber", DESTINATION_NUMBER, "amount", amount)));
		}

		private HttpResponse<String> query(String reference, String accept) throws Exception {
			String encoded = URLEncoder.encode(reference, StandardCharsets.UTF_8).replace("+", "%20");

			return client.send(HttpRequest.newBuilder(uri(URL + "/" + encoded))
				.timeout(Duration.ofSeconds(10))
				.header("Accept", accept)
				.GET()
				.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}

		private HttpResponse<String> logout() throws Exception {
			return post("/api/auth/logout", "");
		}

		private HttpResponse<String> post(String path, String body) throws Exception {
			return client.send(HttpRequest.newBuilder(uri(path))
				.timeout(Duration.ofSeconds(10))
				.header(csrfHeader, csrfToken)
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
				.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}

		@Override
		public void close() {
			client.close();
		}
	}

	private record DatabaseState(long sourceBalance, long destinationBalance, long sourceVersion,
								 long destinationVersion, JsonNode transactions, JsonNode entries,
								 JsonNode idempotencyRequests, JsonNode outboxEvents, long notificationCount) {
	}
}