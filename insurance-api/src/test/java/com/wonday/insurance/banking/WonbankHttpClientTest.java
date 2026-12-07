package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wonday.insurance.banking.WonbankCommunicationException.Reason;

/* kwp6zgnrsh */
@Timeout(30)
@DisplayName("원뱅킹 공통 HTTP 클라이언트 통신 테스트")
class WonbankHttpClientTest {

	private static final String TOKEN = "insurance-test-token";

	private HttpServer server;
	private ExecutorService serverExecutor;
	private HttpClient http;
	private URI baseUrl;
	private WonbankHttpClient client;

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

		serverExecutor = Executors.newFixedThreadPool(4);
		server.setExecutor(serverExecutor);
		server.start();

		baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort());

		http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(2))
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();

		client = client(baseUrl, true, Duration.ofSeconds(5));
	}

	@AfterEach
	void tearDown() throws InterruptedException {
		server.stop(0);
		serverExecutor.shutdownNow();

		http.shutdownNow();

		http.awaitTermination(Duration.ofSeconds(5));
		serverExecutor.awaitTermination(5, TimeUnit.SECONDS);
	}

	@Test
	@DisplayName("POST는 서버 토큰과 JSON 본문을 UTF-8로 전달한다")
	void sendsTokenAndJsonBody() {
		AtomicReference<String> authorization = new AtomicReference<>();
		AtomicReference<String> contentType = new AtomicReference<>();
		AtomicReference<String> accept = new AtomicReference<>();
		AtomicReference<String> requestBody = new AtomicReference<>();

		server.createContext("/api/internal/member-links", exchange -> {
			try {
				authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
				contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
				accept.set(exchange.getRequestHeaders().getFirst("Accept"));

				requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

				reply(exchange, 200, bytes("{\"linked\":true}"));
			} finally {
				exchange.close();
			}
		});

		String body = "{\"name\":\"테스트 회원\"}";

		WonbankHttpResponse response = client.post("/api/internal/member-links", body);

		assertThat(authorization.get()).isEqualTo("Bearer " + TOKEN);
		assertThat(contentType.get()).isEqualTo("application/json");
		assertThat(accept.get()).isEqualTo("application/json");
		assertThat(requestBody.get()).isEqualTo(body);

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.isSuccessful()).isTrue();
		assertThat(response.body()).isEqualTo("{\"linked\":true}");
	}

	@Test
	@DisplayName("GET 요청은 조회 쿼리와 서버 토큰을 전달한다")
	void sendsGetQuery() {
		AtomicReference<String> query = new AtomicReference<>();
		AtomicReference<String> authorization = new AtomicReference<>();

		server.createContext("/api/internal/transactions/premium-payments", exchange -> {
			try {
				query.set(exchange.getRequestURI().getRawQuery());
				authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));

				reply(exchange, 200, bytes("{\"status\":\"SUCCEEDED\"}"));
			} finally {
				exchange.close();
			}
		});

		WonbankHttpResponse response = client.get(
			"/api/internal/transactions/premium-payments" + "?contractId=123&installmentNumber=1");

		assertThat(query.get()).isEqualTo("contractId=123&installmentNumber=1");
		assertThat(authorization.get()).isEqualTo("Bearer " + TOKEN);
		assertThat(response.statusCode()).isEqualTo(200);
	}

	@ParameterizedTest(name = "HTTP 상태={0}")
	@ValueSource(ints = {400, 401, 409, 503})
	@DisplayName("HTTP 오류 응답은 상태와 본문을 그대로 반환한다")
	void preservesHttpErrorResponse(int statusCode) {
		String body = "{\"code\":\"TEST_ERROR\"}";

		server.createContext("/api/internal/test", exchange -> {
			try {
				reply(exchange, statusCode, bytes(body));
			} finally {
				exchange.close();
			}
		});

		WonbankHttpResponse response = client.get("/api/internal/test");

		assertThat(response.statusCode()).isEqualTo(statusCode);
		assertThat(response.body()).isEqualTo(body);
		assertThat(response.isSuccessful()).isFalse();
	}

	@Test
	@DisplayName("응답이 1MB를 초과하면 수신을 중단하고 크기 오류를 반환한다")
	void rejectsOversizedResponse() {
		byte[] oversized = new byte[1_000_001];

		server.createContext("/api/internal/test", exchange -> {
			try {
				reply(exchange, 200, oversized);
			} finally {
				exchange.close();
			}
		});

		assertThatThrownBy(() -> client.get("/api/internal/test")).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.RESPONSE_TOO_LARGE));
	}

	@Test
	@DisplayName("잘못된 UTF-8 응답은 임의의 문자로 대체하지 않고 거절한다")
	void rejectsMalformedUtf8() {
		byte[] invalidUtf8 = {(byte)0xC3, (byte)0x28};

		server.createContext("/api/internal/test", exchange -> {
			try {
				reply(exchange, 200, invalidUtf8);
			} finally {
				exchange.close();
			}
		});

		assertThatThrownBy(() -> client.get("/api/internal/test")).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INVALID_RESPONSE));
	}

	@Test
	@DisplayName("연동이 비활성화되면 서버에 요청하지 않는다")
	void doesNotCallWhenDisabled() {
		AtomicInteger calls = new AtomicInteger();

		server.createContext("/api/internal/test", exchange -> {
			try {
				calls.incrementAndGet();
				reply(exchange, 200, bytes("{}"));
			} finally {
				exchange.close();
			}
		});

		WonbankHttpClient disabled = client(baseUrl, false, Duration.ofSeconds(5));

		assertThatThrownBy(() -> disabled.get("/api/internal/test")).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.NOT_CONFIGURED));

		assertThat(calls.get()).isZero();
	}

	@ParameterizedTest(name = "거절할 경로={0}")
	@ValueSource(strings = {"http://example.invalid/api/internal/test", "//example.invalid/api/internal/test",
		"/api/auth/login", "/api/internal/../auth/login", "/api/internal/%2e%2e/auth/login",
		"/api/internal/test#fragment"})
	@DisplayName("다른 서버 주소나 허용하지 않는 API 경로는 거절한다")
	void rejectsUnsupportedPath(String path) {
		assertThatThrownBy(() -> client.get(path)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("리다이렉트 응답을 따라 추가 요청하지 않는다")
	void doesNotFollowRedirect() {
		AtomicInteger redirectedCalls = new AtomicInteger();

		server.createContext("/api/internal/redirect", exchange -> {
			try {
				exchange.getResponseHeaders().set("Location", baseUrl + "/api/internal/target");

				exchange.sendResponseHeaders(302, -1);
			} finally {
				exchange.close();
			}
		});

		server.createContext("/api/internal/target", exchange -> {
			try {
				redirectedCalls.incrementAndGet();
				reply(exchange, 200, bytes("{}"));
			} finally {
				exchange.close();
			}
		});

		WonbankHttpResponse response = client.get("/api/internal/redirect");

		assertThat(response.statusCode()).isEqualTo(302);
		assertThat(response.isSuccessful()).isFalse();
		assertThat(redirectedCalls.get()).isZero();
	}

	@Test
	@DisplayName("헤더 이후 본문이 멈춰도 시간 내 요청을 취소하고 다음 요청을 처리한다")
	void cancelsStalledBodyAndProcessesNextRequest() throws Exception {
		CountDownLatch headersSent = new CountDownLatch(1);
		CountDownLatch disconnected = new CountDownLatch(1);

		try (ServerSocket rawServer = new ServerSocket()) {
			rawServer.bind(new InetSocketAddress("127.0.0.1", 0));
			rawServer.setSoTimeout(5_000);

			Future<Void> receiver = serverExecutor.submit(() -> {
				// 첫 요청은 본문을 끝내지 않고 기다린다.
				try (Socket socket = rawServer.accept()) {
					socket.setSoTimeout(5_000);
					readHeaders(socket.getInputStream());

					socket.getOutputStream()
						.write(bytes(
							"HTTP/1.1 200 OK\r\n" + "Content-Type: application/json\r\n" + "Content-Length: 1000\r\n"
								+ "Connection: close\r\n" + "\r\n" + "{"));
					socket.getOutputStream().flush();

					headersSent.countDown();

					try {
						// 요청 취소 시 EOF 또는 연결 초기화가 관측돼야 한다.
						int received = socket.getInputStream().read();
						assertThat(received).isEqualTo(-1);
					} catch (SocketException exception) {
						// 취소로 인한 연결 초기화도 정상이다.
					}

					disconnected.countDown();
				}

				// 취소 이후의 새 요청은 정상 응답한다.
				try (Socket socket = rawServer.accept()) {
					socket.setSoTimeout(5_000);
					readHeaders(socket.getInputStream());

					byte[] body = bytes("{\"ok\":true}");

					String headers =
						"HTTP/1.1 200 OK\r\n" + "Content-Type: application/json\r\n" + "Content-Length: " + body.length
							+ "\r\n" + "Connection: close\r\n" + "\r\n";

					socket.getOutputStream().write(bytes(headers));
					socket.getOutputStream().write(body);
					socket.getOutputStream().flush();
				}

				return null;
			});

			URI rawBaseUrl = URI.create("http://127.0.0.1:" + rawServer.getLocalPort());

			// 멈춘 본문을 기다리는 시간이 곧 테스트 시간이므로 짧게 둔다. 로컬 소켓 응답에는 충분하다.
			WonbankHttpClient shortTimeoutClient = client(rawBaseUrl, true, Duration.ofMillis(500));

			assertThatThrownBy(() -> shortTimeoutClient.get("/api/internal/stalled")).isInstanceOfSatisfying(
				WonbankCommunicationException.class,
				exception -> assertThat(exception.getReason()).isEqualTo(Reason.TIMEOUT));

			assertThat(headersSent.await(2, TimeUnit.SECONDS)).isTrue();

			assertThat(disconnected.await(5, TimeUnit.SECONDS)).isTrue();

			WonbankHttpResponse next = shortTimeoutClient.get("/api/internal/next");

			assertThat(next.statusCode()).isEqualTo(200);
			assertThat(next.body()).isEqualTo("{\"ok\":true}");

			receiver.get(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("설정과 응답의 문자열 표현에 토큰이나 본문을 노출하지 않는다")
	void redactsSensitiveValues() {
		WonbankProperties properties = properties(baseUrl, true, Duration.ofSeconds(5));

		WonbankHttpResponse response = new WonbankHttpResponse(200, "{\"identityNumber\":\"test-sensitive-value\"}");

		assertThat(properties.toString()).doesNotContain(TOKEN);
		assertThat(response.toString()).doesNotContain("test-sensitive-value");
	}

	private WonbankHttpClient client(URI url, boolean enabled, Duration responseTimeout) {
		return new WonbankHttpClient(http, properties(url, enabled, responseTimeout));
	}

	private WonbankProperties properties(URI url, boolean enabled, Duration responseTimeout) {
		return new WonbankProperties(enabled, url, TOKEN, Duration.ofSeconds(2), responseTimeout);
	}

	private void reply(HttpExchange exchange, int statusCode, byte[] body) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");

		exchange.sendResponseHeaders(statusCode, body.length);
		exchange.getResponseBody().write(body);
	}

	private byte[] bytes(String value) {
		return value.getBytes(StandardCharsets.UTF_8);
	}

	private void readHeaders(InputStream input) throws IOException {
		int lastFourBytes = 0;

		for (int count = 0; count < 32_768; count++) {
			int value = input.read();

			if (value < 0) {
				throw new IOException("요청 헤더 수신 전에 연결이 종료됐습니다.");
			}

			lastFourBytes = (lastFourBytes << 8) | value;

			if (lastFourBytes == 0x0D0A0D0A) {
				return;
			}
		}

		throw new IOException("테스트 요청 헤더가 너무 큽니다.");
	}
}