package com.wonday.wonbankapi.notification;

import static org.assertj.core.api.Assertions.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.notification.dto.BankNotificationSignal;
import com.wonday.wonbankapi.notification.sse.BankNotificationSseRegistry;
import com.wonday.wonbankapi.support.TestFixtures;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DisplayName("은행 알림 SSE 실제 HTTP 통합 테스트")
class BankNotificationStreamIntegrationTest {

	private static final String STREAM = "/api/notifications/stream";
	private static final String FIRST_LOGIN = "sseuser01";
	private static final String SECOND_LOGIN = "sseuser02";
	private static final String PASSWORD = "TestPassword123!";

	private static final BankNotificationSignal SIGNAL = new BankNotificationSignal(
		"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_notification_stream_test");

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
		properties.add("wonbank.outbox.callback.farm-url", () -> "");
		properties.add("wonbank.outbox.callback.farm-token", () -> "");
		properties.add("wonbank.outbox.callback.insurance-url", () -> "");
		properties.add("wonbank.outbox.callback.insurance-token", () -> "");

		properties.add("wonbank.notification.sse.heartbeat-enabled", () -> false);
	}

	@LocalServerPort
	private int port;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private BankNotificationSseRegistry registry;

	private final List<BrowserSession> browsers = new ArrayList<>();
	private final List<SseConnection> streams = new ArrayList<>();

	private Long firstCustomerId;
	private Long secondCustomerId;

	@BeforeEach
	void setUp() {
		// 이 테스트 전용 DB에는 고객 외의 업무 데이터를 만들지 않는다.
		customers.deleteAll();

		firstCustomerId = createCustomer(FIRST_LOGIN).getId();
		secondCustomerId = createCustomer(SECOND_LOGIN).getId();
	}

	@AfterEach
	void tearDown() {
		registry.closeCustomer(firstCustomerId);
		registry.closeCustomer(secondCustomerId);

		for (SseConnection stream : streams) {
			stream.close();
		}

		for (BrowserSession browser : browsers) {
			browser.close();
		}
	}

	@Test
	@DisplayName("실제 로그인 쿠키만으로 SSE를 구독하고 ready 신호를 수신한다")
	void subscribesWithLoginCookie() throws Exception {
		BrowserSession browser = browser();
		browser.login(FIRST_LOGIN);

		SseConnection stream = browser.openStream("text/event-stream");

		assertThat(stream.status()).isEqualTo(200);
		assertThat(stream.header("Content-Type")).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
		assertThat(stream.header("Cache-Control")).isEqualTo("no-store");
		assertThat(stream.header("X-Accel-Buffering")).isEqualTo("no");

		SseFrame ready = stream.nextFrame();

		assertThat(ready.eventName()).isEqualTo("ready");
		assertThat(ready.lines()).contains("retry:3000");
		assertThat(objectMapper.readTree(ready.data()).path("connected").asBoolean()).isTrue();
	}

	@Test
	@DisplayName("로그인하지 않은 실제 HTTP 요청은 401로 거절한다")
	void rejectsAnonymousSubscription() throws Exception {
		BrowserSession browser = browser();

		SseConnection stream = browser.openStream("text/event-stream");

		assertThat(stream.status()).isEqualTo(401);
	}

	@Test
	@DisplayName("고객별 SSE 연결에는 해당 고객의 알림 신호만 전달한다")
	void isolatesSignalsByCustomer() throws Exception {
		BrowserSession firstBrowser = browser();
		BrowserSession secondBrowser = browser();

		firstBrowser.login(FIRST_LOGIN);
		secondBrowser.login(SECOND_LOGIN);

		SseConnection firstStream = firstBrowser.openStream("text/event-stream");

		SseConnection secondStream = secondBrowser.openStream("text/event-stream");

		assertThat(firstStream.status()).isEqualTo(200);
		assertThat(secondStream.status()).isEqualTo(200);

		assertThat(firstStream.nextFrame().eventName()).isEqualTo("ready");
		assertThat(secondStream.nextFrame().eventName()).isEqualTo("ready");

		registry.sendNotification(firstCustomerId, SIGNAL);

		// 다른 고객의 연결도 읽을 수 있게 하트비트를 뒤에 보낸다.
		registry.heartbeat();

		SseFrame ownNotification = firstStream.nextFrame();

		assertThat(ownNotification.eventName()).isEqualTo("notification");
		assertThat(ownNotification.eventId()).isEqualTo(SIGNAL.notificationRef());

		JsonNode data = objectMapper.readTree(ownNotification.data());

		assertThat(data.path("notificationRef").asText()).isEqualTo(SIGNAL.notificationRef());
		assertThat(data.has("customerId")).isFalse();
		assertThat(data.has("depositorName")).isFalse();
		assertThat(data.has("code")).isFalse();

		// 타인 알림이 전달됐다면 하트비트보다 먼저 notification 프레임이 나온다.
		SseFrame otherCustomerFrame = secondStream.nextFrame();

		assertThat(otherCustomerFrame.lines()).contains(":heartbeat");
		assertThat(otherCustomerFrame.eventName()).isEmpty();
	}

	@Test
	@DisplayName("실제 로그아웃은 해당 세션의 스트림을 종료하고 재구독을 401로 거절한다")
	void logoutClosesStreamAndRejectsResubscription() throws Exception {
		BrowserSession browser = browser();
		browser.login(FIRST_LOGIN);

		SseConnection stream = browser.openStream("text/event-stream");

		assertThat(stream.status()).isEqualTo(200);
		assertThat(stream.nextFrame().eventName()).isEqualTo("ready");

		assertThat(browser.logout().statusCode()).isEqualTo(204);

		stream.awaitEnd();

		SseConnection afterLogout = browser.openStream("text/event-stream");

		assertThat(afterLogout.status()).isEqualTo(401);
	}

	@Test
	@DisplayName("같은 고객의 한 세션만 로그아웃하면 다른 세션의 스트림은 유지된다")
	void logoutDoesNotCloseAnotherLoginSession() throws Exception {
		BrowserSession firstBrowser = browser();
		BrowserSession secondBrowser = browser();

		firstBrowser.login(FIRST_LOGIN);
		secondBrowser.login(FIRST_LOGIN);

		SseConnection firstStream = firstBrowser.openStream("text/event-stream");

		SseConnection secondStream = secondBrowser.openStream("text/event-stream");

		assertThat(firstStream.nextFrame().eventName()).isEqualTo("ready");
		assertThat(secondStream.nextFrame().eventName()).isEqualTo("ready");

		assertThat(firstBrowser.logout().statusCode()).isEqualTo(204);

		firstStream.awaitEnd();

		registry.sendNotification(firstCustomerId, SIGNAL);

		assertThat(secondStream.nextFrame().eventName()).isEqualTo("notification");
	}

	@Test
	@DisplayName("재로그인으로 세션 ID가 바뀌면 이전 연결은 종료하고 새 연결을 허용한다")
	void loginSessionIdChangeClosesOldStream() throws Exception {
		BrowserSession browser = browser();
		browser.login(FIRST_LOGIN);

		SseConnection oldStream = browser.openStream("text/event-stream");

		assertThat(oldStream.nextFrame().eventName()).isEqualTo("ready");

		browser.login(FIRST_LOGIN);

		oldStream.awaitEnd();

		SseConnection newStream = browser.openStream("text/event-stream");

		assertThat(newStream.status()).isEqualTo(200);
		assertThat(newStream.nextFrame().eventName()).isEqualTo("ready");
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("로그인 후 정지·탈퇴한 고객의 신규 구독은 403으로 거절한다")
	void rejectsNewSubscriptionForInactiveCustomer(CustomerStatus status) throws Exception {

		BrowserSession browser = browser();
		browser.login(FIRST_LOGIN);

		BankCustomer customer = customers.findById(firstCustomerId).orElseThrow();

		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		SseConnection stream = browser.openStream("text/event-stream");

		assertThat(stream.status()).isEqualTo(403);
		assertThat(stream.header("Content-Type")).startsWith(MediaType.APPLICATION_JSON_VALUE);

		JsonNode error = objectMapper.readTree(stream.readErrorBody());

		assertThat(error.path("code").asText()).isEqualTo("ACCESS_DENIED");
	}

	@Test
	@DisplayName("로그인 고객이 DB에서 삭제되면 신규 구독은 401로 거절한다")
	void rejectsSubscriptionForDeletedCustomer() throws Exception {
		BrowserSession browser = browser();
		browser.login(FIRST_LOGIN);

		customers.deleteById(firstCustomerId);

		SseConnection stream = browser.openStream("text/event-stream");

		assertThat(stream.status()).isEqualTo(401);

		JsonNode error = objectMapper.readTree(stream.readErrorBody());

		assertThat(error.path("code").asText()).isEqualTo("UNAUTHORIZED");
	}

	@Test
	@DisplayName("미지원 Accept 헤더는 인증 오류로 바뀌지 않고 406을 반환한다")
	void unsupportedAcceptReturns406() throws Exception {
		BrowserSession browser = browser();
		browser.login(FIRST_LOGIN);

		SseConnection response = browser.openStream("application/xml");

		assertThat(response.status()).isEqualTo(406);
		assertThat(response.header("Cache-Control")).isEqualTo("no-store");
		assertThat(response.readErrorBody()).isEmpty();
	}

	@Test
	@DisplayName("여섯 번째 연결은 429이며 기존 연결 종료 후 다시 구독할 수 있다")
	void enforcesConnectionLimitThroughHttp() throws Exception {
		BrowserSession browser = browser();
		browser.login(FIRST_LOGIN);

		for (int index = 0; index < 5; index++) {
			SseConnection stream = browser.openStream("text/event-stream");

			assertThat(stream.status()).isEqualTo(200);
			assertThat(stream.nextFrame().eventName()).isEqualTo("ready");
		}

		SseConnection rejected = browser.openStream("text/event-stream");

		assertThat(rejected.status()).isEqualTo(429);
		assertThat(objectMapper.readTree(rejected.readErrorBody()).path("code").asText()).isEqualTo(
			"SSE_CONNECTION_LIMIT");

		registry.closeCustomer(firstCustomerId);

		SseConnection reopened = browser.openStream("text/event-stream");

		assertThat(reopened.status()).isEqualTo(200);
		assertThat(reopened.nextFrame().eventName()).isEqualTo("ready");
	}

	private BankCustomer createCustomer(String loginId) {
		return customers.saveAndFlush(
			new BankCustomer(loginId, passwordEncoder.encode(PASSWORD), "SSE 테스트 고객", "01012345678",
				NationalityType.DOMESTIC, LocalDateTime.now(ZoneOffset.UTC).minusDays(1)));
	}

	private BrowserSession browser() {
		BrowserSession browser = new BrowserSession();
		browsers.add(browser);
		return browser;
	}

	private URI uri(String path) {
		return URI.create("http://127.0.0.1:" + port + path);
	}

	private final class BrowserSession implements AutoCloseable {

		private final HttpClient client;

		private String csrfHeader;
		private String csrfToken;

		private BrowserSession() {
			CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);

			client = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.cookieHandler(cookies)
				.connectTimeout(Duration.ofSeconds(5))
				.followRedirects(HttpClient.Redirect.NEVER)
				.build();
		}

		private void login(String loginId) throws Exception {
			refreshCsrf();

			HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/api/auth/login"))
				.timeout(Duration.ofSeconds(10))
				.header(csrfHeader, csrfToken)
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString("""
					{
					  "loginId": "%s",
					  "password": "%s"
					}
					""".formatted(loginId, PASSWORD), StandardCharsets.UTF_8))
				.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

			assertThat(response.statusCode()).isEqualTo(204);

			// 로그인 과정에서 CSRF 토큰이 교체되므로 다시 조회한다.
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

			assertThat(csrfHeader).isNotBlank();
			assertThat(csrfToken).isNotBlank();
		}

		private HttpResponse<String> logout() throws Exception {
			return client.send(HttpRequest.newBuilder(uri("/api/auth/logout"))
				.timeout(Duration.ofSeconds(10))
				.header(csrfHeader, csrfToken)
				.POST(HttpRequest.BodyPublishers.noBody())
				.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}

		private SseConnection openStream(String accept) throws Exception {
			// GET 구독 요청에는 CSRF 헤더를 넣지 않는다.
			HttpResponse<InputStream> response = client.send(HttpRequest.newBuilder(uri(STREAM))
				.timeout(Duration.ofSeconds(10))
				.header("Accept", accept)
				.GET()
				.build(), HttpResponse.BodyHandlers.ofInputStream());

			SseConnection stream = new SseConnection(response);
			streams.add(stream);

			return stream;
		}

		@Override
		public void close() {
			client.close();
		}
	}

	private static final class SseConnection implements AutoCloseable {

		private final HttpResponse<InputStream> response;
		private final BufferedReader reader;
		private final ExecutorService readerExecutor = Executors.newSingleThreadExecutor();

		private final AtomicBoolean closed = new AtomicBoolean();

		private SseConnection(HttpResponse<InputStream> response) {
			this.response = response;
			this.reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8));
		}

		private int status() {
			return response.statusCode();
		}

		private String header(String name) {
			return response.headers().firstValue(name).orElse("");
		}

		private SseFrame nextFrame() throws Exception {
			Future<SseFrame> result = readerExecutor.submit(() -> {
				List<String> lines = new ArrayList<>();

				String line;

				while ((line = reader.readLine()) != null) {
					if (line.isEmpty()) {
						if (!lines.isEmpty()) {
							return new SseFrame(List.copyOf(lines));
						}
					} else {
						lines.add(line);
					}
				}

				throw new IOException("SSE 프레임을 받기 전에 연결이 종료됐습니다.");
			});

			return result.get(5, TimeUnit.SECONDS);
		}

		private String readErrorBody() throws Exception {
			Future<String> result = readerExecutor.submit(
				() -> new String(response.body().readAllBytes(), StandardCharsets.UTF_8));

			return result.get(5, TimeUnit.SECONDS);
		}

		private void awaitEnd() throws Exception {
			Future<Boolean> result = readerExecutor.submit(() -> {
				try {
					while (reader.readLine() != null) {
						// 서버가 연결을 종료할 때까지 남은 데이터를 소비한다.
					}
				} catch (IOException exception) {
					// 서버 측 연결 종료가 IOException으로 보일 수도 있다.
					return true;
				}

				return true;
			});

			assertThat(result.get(5, TimeUnit.SECONDS)).isTrue();
		}

		@Override
		public void close() {
			if (!closed.compareAndSet(false, true)) {
				return;
			}

			try {
				response.body().close();
			} catch (IOException exception) {
				// 테스트 종료 시 이미 끊어진 스트림의 정리 오류는 무시한다.
			} finally {
				readerExecutor.shutdownNow();
			}
		}
	}

	private record SseFrame(List<String> lines) {

		private String eventName() {
			return field("event:");
		}

		private String eventId() {
			return field("id:");
		}

		private String data() {
			return lines.stream()
				.filter(line -> line.startsWith("data:"))
				.map(line -> line.substring("data:".length()).stripLeading())
				.collect(Collectors.joining("\n"));
		}

		private String field(String prefix) {
			return lines.stream()
				.filter(line -> line.startsWith(prefix))
				.map(line -> line.substring(prefix.length()).stripLeading())
				.findFirst()
				.orElse("");
		}
	}
}