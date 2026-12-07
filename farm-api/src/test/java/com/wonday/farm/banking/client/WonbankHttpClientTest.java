package com.wonday.farm.banking.client;

import static org.assertj.core.api.Assertions.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wonday.farm.banking.config.WonbankProperties;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.exception.WonbankCommunicationException.Reason;

/* kwp6zgnrsh */
@DisplayName("농업 원뱅킹 HTTP 클라이언트 테스트")
class WonbankHttpClientTest {

	private static final String TOKEN = "farm-test-service-token";

	private HttpServer server;
	private ExecutorService serverExecutor;
	private HttpClient jdkClient;
	private URI baseUrl;

	private final CountDownLatch releaseBody = new CountDownLatch(1);

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

		serverExecutor = Executors.newCachedThreadPool();
		server.setExecutor(serverExecutor);
		server.start();

		baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort());

		jdkClient = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(2))
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}

	@AfterEach
	void tearDown() throws InterruptedException {
		releaseBody.countDown();

		server.stop(0);

		// 진행 중인 테스트 HTTP 요청도 종료한다.
		jdkClient.shutdownNow();

		serverExecutor.shutdownNow();

		assertThat(serverExecutor.awaitTermination(5, TimeUnit.SECONDS)).as("테스트 HTTP 서버 작업이 종료되어야 한다").isTrue();
	}

	@Test
	@DisplayName("GET 요청에 농업 서버 토큰과 JSON Accept 헤더를 전달한다")
	void sendsGetWithServiceToken() {
		AtomicReference<String> method = new AtomicReference<>();
		AtomicReference<String> authorization = new AtomicReference<>();
		AtomicReference<String> accept = new AtomicReference<>();
		AtomicReference<String> cookie = new AtomicReference<>();

		server.createContext("/api/internal/test", exchange -> {
			method.set(exchange.getRequestMethod());
			authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
			accept.set(exchange.getRequestHeaders().getFirst("Accept"));
			cookie.set(exchange.getRequestHeaders().getFirst("Cookie"));

			respond(exchange, 200, "{\"status\":\"OK\"}");
		});

		WonbankHttpResponse response = client(true, Duration.ofSeconds(3)).get("/api/internal/test");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).isEqualTo("{\"status\":\"OK\"}");

		assertThat(method.get()).isEqualTo("GET");
		assertThat(authorization.get()).isEqualTo("Bearer " + TOKEN);
		assertThat(accept.get()).isEqualTo("application/json");
		assertThat(cookie.get()).isNull();

		assertThat(response.toString()).doesNotContain(response.body());
	}

	@Test
	@DisplayName("POST 요청은 JSON 본문을 UTF-8로 전달한다")
	void sendsPostBodyAsUtf8() {
		AtomicReference<String> method = new AtomicReference<>();
		AtomicReference<String> contentType = new AtomicReference<>();
		AtomicReference<String> requestBody = new AtomicReference<>();

		server.createContext("/api/internal/test", exchange -> {
			method.set(exchange.getRequestMethod());
			contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

			respond(exchange, 200, "{\"message\":\"처리 완료\"}");
		});

		String body = "{\"name\":\"테스트 회원\"}";

		WonbankHttpResponse response = client(true, Duration.ofSeconds(3)).post("/api/internal/test", body);

		assertThat(method.get()).isEqualTo("POST");
		assertThat(contentType.get()).isEqualTo("application/json");
		assertThat(requestBody.get()).isEqualTo(body);

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).isEqualTo("{\"message\":\"처리 완료\"}");
	}

	@Test
	@DisplayName("서버의 오류 응답도 재시도 없이 호출자에게 전달한다")
	void returnsErrorWithoutRetrying() {
		AtomicInteger calls = new AtomicInteger();

		server.createContext("/api/internal/test", exchange -> {
			calls.incrementAndGet();

			respond(exchange, 503, "{\"code\":\"SERVICE_UNAVAILABLE\"}");
		});

		WonbankHttpResponse response = client(true, Duration.ofSeconds(3)).post("/api/internal/test", "{}");

		assertThat(response.statusCode()).isEqualTo(503);
		assertThat(calls.get()).isEqualTo(1);
	}

	@Test
	@DisplayName("헤더 이후 본문이 멈추면 제한 시간 내 실패하고 다음 요청은 처리한다")
	void timesOutStalledBodyAndAllowsNextRequest() {
		server.createContext("/api/internal/stalled", exchange -> {
			try {
				exchange.sendResponseHeaders(200, 100);

				// 일부 본문만 전송하고 나머지는 완료하지 않는다.
				exchange.getResponseBody().write('{');
				exchange.getResponseBody().flush();

				releaseBody.await(10, TimeUnit.SECONDS);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
			} finally {
				exchange.close();
			}
		});

		server.createContext("/api/internal/healthy", exchange -> respond(exchange, 200, "{\"status\":\"OK\"}"));

		WonbankHttpClient client = client(true, Duration.ofMillis(500));

		long started = System.nanoTime();

		assertThatThrownBy(() -> client.get("/api/internal/stalled")).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.TIMEOUT));

		Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

		assertThat(elapsed).isLessThan(Duration.ofSeconds(3));

		// 다음 요청은 더 여유 있는 제한 시간으로 검증한다.
		WonbankHttpResponse healthy = client(true, Duration.ofSeconds(3)).get("/api/internal/healthy");

		assertThat(healthy.statusCode()).isEqualTo(200);
	}

	@Test
	@DisplayName("허용 크기를 초과하는 응답 본문은 중단한다")
	void rejectsOversizedResponse() {
		byte[] oversized = new byte[1_000_001];
		Arrays.fill(oversized, (byte)'x');

		server.createContext("/api/internal/test", exchange -> {
			try {
				exchange.sendResponseHeaders(200, oversized.length);
				exchange.getResponseBody().write(oversized);
			} finally {
				exchange.close();
			}
		});

		assertThatThrownBy(() -> client(true, Duration.ofSeconds(3)).get("/api/internal/test")).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.RESPONSE_TOO_LARGE));
	}

	@Test
	@DisplayName("유효하지 않은 UTF-8 응답은 거절한다")
	void rejectsMalformedUtf8() {
		server.createContext("/api/internal/test", exchange -> {
			byte[] invalid = {(byte)0xC3, (byte)0x28};

			try {
				exchange.sendResponseHeaders(200, invalid.length);
				exchange.getResponseBody().write(invalid);
			} finally {
				exchange.close();
			}
		});

		assertThatThrownBy(() -> client(true, Duration.ofSeconds(3)).get("/api/internal/test")).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INVALID_RESPONSE));
	}

	@Test
	@DisplayName("리다이렉트는 따라가지 않고 원래 응답을 반환한다")
	void doesNotFollowRedirects() {
		AtomicInteger destinationCalls = new AtomicInteger();

		server.createContext("/api/internal/redirect", exchange -> {
			try {
				exchange.getResponseHeaders().set("Location", baseUrl.resolve("/api/internal/destination").toString());
				exchange.sendResponseHeaders(302, -1);
			} finally {
				exchange.close();
			}
		});

		server.createContext("/api/internal/destination", exchange -> {
			destinationCalls.incrementAndGet();
			respond(exchange, 200, "{}");
		});

		WonbankHttpResponse response = client(true, Duration.ofSeconds(3)).get("/api/internal/redirect");

		assertThat(response.statusCode()).isEqualTo(302);
		assertThat(destinationCalls.get()).isZero();
	}

	@Test
	@DisplayName("연동 비활성 상태에서는 HTTP 요청을 보내지 않는다")
	void doesNotSendWhenDisabled() {
		AtomicInteger calls = new AtomicInteger();

		server.createContext("/api/internal/test", exchange -> {
			calls.incrementAndGet();
			respond(exchange, 200, "{}");
		});

		assertThatThrownBy(() -> client(false, Duration.ofSeconds(3)).get("/api/internal/test")).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.NOT_CONFIGURED));

		assertThat(calls.get()).isZero();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"http://example.com/api/internal/test", "//example.com/api/internal/test", "/api/auth/me",
		"/api/internal/../test", "/api/internal/test?token=value", "/api/internal/test#fragment",
		"/api/internal/%2e%2e/test", "http://["})
	@DisplayName("외부 주소나 허용되지 않은 내부 경로는 요청 전에 거절한다")
	void rejectsUnsupportedPaths(String path) {
		assertThatThrownBy(() -> client(true, Duration.ofSeconds(3)).get(path)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("멱등성 키를 지정한 POST는 해당 헤더를 정확히 한 번 전달한다")
	void sendsIdempotencyKey() {
		AtomicReference<String> receivedKey = new AtomicReference<>();
		AtomicInteger headerCount = new AtomicInteger();

		server.createContext("/api/internal/test", exchange -> {
			receivedKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));

			headerCount.set(exchange.getRequestHeaders().get("Idempotency-Key").size());

			respond(exchange, 200, "{}");
		});

		String requestKey = "one-won-start-test-001";

		WonbankHttpResponse response = client(true, Duration.ofSeconds(3)).post("/api/internal/test", "{}", requestKey);

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(receivedKey.get()).isEqualTo(requestKey);
		assertThat(headerCount.get()).isEqualTo(1);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "request key", "요청키", "request\nkey", "request\r\nkey"})
	@DisplayName("잘못된 멱등성 키는 HTTP 요청 전에 거절한다")
	void rejectsInvalidIdempotencyKey(String requestKey) {
		AtomicInteger calls = new AtomicInteger();

		server.createContext("/api/internal/test", exchange -> {
			calls.incrementAndGet();
			respond(exchange, 200, "{}");
		});

		assertThatThrownBy(
			() -> client(true, Duration.ofSeconds(3)).post("/api/internal/test", "{}", requestKey)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(calls.get()).isZero();
	}

	@Test
	@DisplayName("JSON 본문이 없는 POST는 키 유무와 관계없이 전송 전에 거절한다")
	void rejectsMissingPostBody() {
		AtomicInteger calls = new AtomicInteger();
		server.createContext("/api/internal/test", exchange -> {
			calls.incrementAndGet();
			respond(exchange, 200, "{}");
		});
		WonbankHttpClient client = client(true, Duration.ofSeconds(3));
		assertThatThrownBy(() -> client.post("/api/internal/test", null)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> client.post("/api/internal/test", null, "test-key"))
			.isInstanceOf(NullPointerException.class);
		assertThat(calls.get()).isZero();
	}

	private WonbankHttpClient client(boolean enabled, Duration responseTimeout) {
		WonbankProperties properties = new WonbankProperties(enabled, baseUrl, TOKEN, Duration.ofSeconds(2),
			responseTimeout);

		return new WonbankHttpClient(jdkClient, properties);
	}

	private void respond(HttpExchange exchange, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);

		try {
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
		} finally {
			exchange.close();
		}
	}
}
