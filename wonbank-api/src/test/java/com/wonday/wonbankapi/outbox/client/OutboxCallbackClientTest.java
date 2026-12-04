package com.wonday.wonbankapi.outbox.client;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.config.OutboxCallbackSettings;
import com.wonday.wonbankapi.outbox.config.OutboxHttpConfig;
import com.wonday.wonbankapi.outbox.dto.ClaimedOutboxEvent;
import com.wonday.wonbankapi.outbox.dto.TransactionSucceededEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.exception.OutboxDeliveryException;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@DisplayName("outbox 외부 HTTP 통지 클라이언트 테스트")
class OutboxCallbackClientTest {

	private static final String FARM_TOKEN = "farm-callback-test-token";
	private static final String INSURANCE_TOKEN = "insurance-callback-test-token";

	private static final String EVENT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String TRANSACTION_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String LOCK_TOKEN = "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa";

	private static final String SOURCE_REF = "dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb";

	private static final String DESTINATION_REF = "eeeeeeee-ffff-4aaa-8bbb-cccccccccccc";

	private final ObjectMapper objectMapper = JsonMapper.builder().build();

	private final ConcurrentLinkedQueue<ReceivedRequest> received = new ConcurrentLinkedQueue<>();

	private HttpServer server;
	private ExecutorService executor;
	private HttpClient httpClient;
	private OutboxCallbackSettings settings;
	private OutboxCallbackClient client;
	private String baseUrl;

	private volatile int responseStatus;

	@BeforeEach
	void setUp() throws IOException {
		responseStatus = 204;

		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

		executor = Executors.newCachedThreadPool();
		server.setExecutor(executor);

		baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

		server.createContext("/farm", this::handle);
		server.createContext("/insurance", this::handle);
		server.createContext("/redirect", this::handle);
		server.createContext("/target", this::handle);
		server.start();

		httpClient = new OutboxHttpConfig().outboxHttpClient(1L, 5L);

		settings = new OutboxCallbackSettings(baseUrl + "/farm", FARM_TOKEN, baseUrl + "/insurance", INSURANCE_TOKEN);

		client = newClient(httpClient, settings);
	}

	@AfterEach
	void tearDown() throws InterruptedException {
		// 인터럽트 복구 테스트의 영향이 다른 테스트에 남지 않게 한다.
		Thread.interrupted();

		httpClient.close();
		server.stop(0);
		executor.shutdownNow();
		executor.awaitTermination(5, TimeUnit.SECONDS);
	}

	@ParameterizedTest
	@CsvSource({"FARM, SALARY, /farm, farm-callback-test-token",
		"FARM, ONE_WON_VERIFICATION, /farm, farm-callback-test-token",
		"INSURANCE, PREMIUM, /insurance, insurance-callback-test-token",
		"INSURANCE, CLAIM_PAYOUT, /insurance, insurance-callback-test-token",
		"INSURANCE, ONE_WON_VERIFICATION, /insurance, insurance-callback-test-token"})
	@DisplayName("호출 서비스에 맞는 URL·토큰·이벤트 키로 저장된 JSON을 그대로 전달한다")
	void sendsEventToCorrectService(ClientService serviceCode, TransactionType type, String expectedPath,
		String expectedToken) {
		ClaimedOutboxEvent claimed = claimed(serviceCode, type);

		assertThatCode(() -> client.deliver(claimed)).doesNotThrowAnyException();

		assertThat(received).hasSize(1);

		ReceivedRequest request = received.element();

		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.path()).isEqualTo(expectedPath);
		assertThat(request.authorization()).isEqualTo("Bearer " + expectedToken);
		assertThat(request.idempotencyKey()).isEqualTo(EVENT_REF);
		assertThat(request.contentType()).isEqualTo("application/json");
		assertThat(request.accept()).isEqualTo("application/json");

		// JSON을 다시 직렬화하지 않고 저장된 문자열을 그대로 전송한다.
		assertThat(request.body()).isEqualTo(claimed.payload());

		assertThat(objectMapper.readTree(request.body()).path("eventRef").asText()).isEqualTo(EVENT_REF);

		assertThat(objectMapper.readTree(request.body()).has("depositorName")).isFalse();

		assertThat(request.body()).doesNotContain("lockToken", LOCK_TOKEN);
	}

	@ParameterizedTest
	@ValueSource(ints = {200, 204})
	@DisplayName("수신 서버의 200 또는 204 응답을 성공으로 처리한다")
	void acceptsAcknowledgementStatus(int status) {
		responseStatus = status;

		assertThatCode(
			() -> client.deliver(claimed(ClientService.FARM, TransactionType.SALARY))).doesNotThrowAnyException();

		assertThat(received).hasSize(1);
	}

	@Test
	@DisplayName("재전송해도 동일한 이벤트 키와 본문을 전달한다")
	void preservesEventIdentityOnRetry() {
		ClaimedOutboxEvent first = claimed(ClientService.FARM, TransactionType.SALARY);

		ClaimedOutboxEvent retry = new ClaimedOutboxEvent(first.eventId(), first.eventRef(), first.transactionId(),
			first.eventType(), first.payload(), "ffffffff-aaaa-4bbb-8ccc-dddddddddddd", 2, first.occurredAt(),
			first.lockedUntil().plusSeconds(60));

		client.deliver(first);
		client.deliver(retry);

		List<ReceivedRequest> requests = List.copyOf(received);

		assertThat(requests).hasSize(2);
		assertThat(requests.get(0).idempotencyKey()).isEqualTo(requests.get(1).idempotencyKey());
		assertThat(requests.get(0).body()).isEqualTo(requests.get(1).body());
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"TRANSFER", "MOCK_FUNDING"})
	@DisplayName("원뱅킹 내부 거래는 외부 통지 설정 없이도 HTTP 요청을 보내지 않는다")
	void skipsWonbankInternalTransactions(TransactionType type) {
		OutboxCallbackSettings emptySettings = new OutboxCallbackSettings("", "", "", "");

		OutboxCallbackClient internalClient = newClient(httpClient, emptySettings);

		assertThatCode(() -> internalClient.deliver(claimed(ClientService.WONBANK, type))).doesNotThrowAnyException();

		assertThat(received).isEmpty();
	}

	@Test
	@DisplayName("외부 통지 설정이 없으면 전송하지 않고 설정 오류를 반환한다")
	void rejectsMissingCallbackConfiguration() {
		OutboxCallbackSettings emptySettings = new OutboxCallbackSettings("", "", "", "");

		OutboxCallbackClient unconfigured = newClient(httpClient, emptySettings);

		assertError(() -> unconfigured.deliver(claimed(ClientService.FARM, TransactionType.SALARY)),
			"CALLBACK_NOT_CONFIGURED");

		assertThat(received).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = {201, 202, 400, 401, 403, 409, 429, 500, 503})
	@DisplayName("200·204 외의 상태는 수신 완료로 인정하지 않는다")
	void rejectsUnacknowledgedStatus(int status) {
		responseStatus = status;

		assertError(() -> client.deliver(claimed(ClientService.FARM, TransactionType.SALARY)),
			"CALLBACK_HTTP_" + status);

		assertThat(received).hasSize(1);
	}

	@Test
	@DisplayName("리다이렉트를 따라가지 않고 다른 경로에 토큰을 전달하지 않는다")
	void doesNotFollowRedirect() {
		OutboxCallbackSettings redirectSettings = new OutboxCallbackSettings(baseUrl + "/redirect", FARM_TOKEN, "", "");

		OutboxCallbackClient redirectClient = newClient(httpClient, redirectSettings);

		assertError(() -> redirectClient.deliver(claimed(ClientService.FARM, TransactionType.SALARY)),
			"CALLBACK_HTTP_302");

		assertThat(received).extracting(ReceivedRequest::path).containsExactly("/redirect");
	}

	@ParameterizedTest
	@ValueSource(strings = {"null", "{}", "invalid-json"})
	@DisplayName("해석할 수 없거나 필수 정보가 없는 이벤트는 전송하지 않는다")
	void rejectsInvalidPayload(String payload) {
		ClaimedOutboxEvent original = claimed(ClientService.FARM, TransactionType.SALARY);

		assertError(() -> client.deliver(withPayload(original, payload)), "INVALID_EVENT_PAYLOAD");

		assertThat(received).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"schemaVersion", "eventRef", "eventType", "status", "clientService", "amount", "currency",
		"transactionRef", "businessReference", "completedAt"})
	@DisplayName("이벤트 식별값·거래 정보·수신 서비스가 잘못되면 HTTP 전송 전에 거절한다")
	void rejectsMismatchedEvent(String invalidField) {
		ClaimedOutboxEvent original = claimed(ClientService.FARM, TransactionType.SALARY);

		ObjectNode body = (ObjectNode)objectMapper.readTree(original.payload());

		switch (invalidField) {
			case "schemaVersion" -> body.put("schemaVersion", 2);
			case "eventRef" -> body.put("eventRef", TRANSACTION_REF);
			case "eventType" -> body.put("eventType", "UNSUPPORTED_EVENT");
			case "status" -> body.put("status", "FAILED");
			case "clientService" -> body.put("clientService", "INSURANCE");
			case "amount" -> body.put("amount", 0);
			case "currency" -> body.put("currency", "USD");
			case "transactionRef" -> body.put("transactionRef", "");
			case "businessReference" -> body.put("businessReference", "");
			case "completedAt" -> body.putNull("completedAt");
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		String payload = objectMapper.writeValueAsString(body);

		assertError(() -> client.deliver(withPayload(original, payload)), "INVALID_EVENT_PAYLOAD");

		assertThat(received).isEmpty();
	}

	@ParameterizedTest
	@MethodSource("communicationFailures")
	@DisplayName("통신 오류를 분류하고 인터럽트 발생 시 스레드 상태를 복구한다")
	void classifiesCommunicationFailure(Exception failure, String expectedCode) throws Exception {
		HttpClient failingHttpClient = mock(HttpClient.class);

		when(failingHttpClient.send(any(HttpRequest.class),
			ArgumentMatchers.<HttpResponse.BodyHandler<Void>>any())).thenThrow(failure);

		OutboxCallbackClient failingClient = newClient(failingHttpClient, settings);

		try {
			assertThatThrownBy(() -> failingClient.deliver(
				claimed(ClientService.FARM, TransactionType.SALARY))).isInstanceOfSatisfying(
				OutboxDeliveryException.class,
				exception -> assertThat(exception.getErrorCode()).isEqualTo(expectedCode)).hasCause(failure);

			assertThat(Thread.currentThread().isInterrupted()).isEqualTo(failure instanceof InterruptedException);

			assertThat(received).isEmpty();
		} finally {
			Thread.interrupted();
		}
	}

	@ParameterizedTest
	@CsvSource({"0, 60", "61, 120", "5, 5", "5, 4"})
	@DisplayName("요청 제한 시간이 범위를 벗어나거나 작업 기한 이상이면 구성을 거절한다")
	void rejectsInvalidTimeout(long requestTimeoutSeconds, long leaseSeconds) {
		assertThatThrownBy(() -> new OutboxCallbackClient(httpClient, settings, objectMapper, requestTimeoutSeconds,
			leaseSeconds)).isInstanceOf(IllegalStateException.class);
	}

	private void handle(HttpExchange exchange) throws IOException {
		try {
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

			String path = exchange.getRequestURI().getPath();

			received.add(new ReceivedRequest(exchange.getRequestMethod(), path,
				exchange.getRequestHeaders().getFirst("Authorization"),
				exchange.getRequestHeaders().getFirst("Idempotency-Key"),
				exchange.getRequestHeaders().getFirst("Content-Type"), exchange.getRequestHeaders().getFirst("Accept"),
				body));

			if (path.equals("/redirect")) {
				exchange.getResponseHeaders().set("Location", baseUrl + "/target");

				exchange.sendResponseHeaders(302, -1);
			} else {
				exchange.sendResponseHeaders(responseStatus, -1);
			}
		} finally {
			exchange.close();
		}
	}

	private ClaimedOutboxEvent claimed(ClientService clientService, TransactionType type) {
		OffsetDateTime completedAt = TestFixtures.nowUtc()
			.atOffset(ZoneOffset.UTC)
			.withOffsetSameInstant(ZoneOffset.ofHours(9));

		String businessReference = switch (type) {
			case SALARY -> "salary:789";
			case PREMIUM -> "premium:123:1";
			case CLAIM_PAYOUT -> "claim-payout:456";
			default -> TRANSACTION_REF;
		};

		TransactionSucceededEvent body = new TransactionSucceededEvent(1, EVENT_REF, OutboxEvent.TRANSACTION_SUCCEEDED,
			completedAt, clientService, TRANSACTION_REF, type, businessReference,
			type == TransactionType.MOCK_FUNDING ? null : SOURCE_REF, DESTINATION_REF,
			type == TransactionType.ONE_WON_VERIFICATION ? 1L : 1_000L, "KRW", Status.SUCCEEDED, completedAt);

		// 공백과 줄바꿈도 원문 그대로 전송하는지 확인한다.
		String payload = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(body);

		return new ClaimedOutboxEvent(400L, EVENT_REF, 300L, OutboxEvent.TRANSACTION_SUCCEEDED, payload, LOCK_TOKEN, 1,
			TestFixtures.nowUtc(), TestFixtures.nowUtc().plusSeconds(60));
	}

	private ClaimedOutboxEvent withPayload(ClaimedOutboxEvent original, String payload) {
		return new ClaimedOutboxEvent(original.eventId(), original.eventRef(), original.transactionId(),
			original.eventType(), payload, original.lockToken(), original.attemptCount(), original.occurredAt(),
			original.lockedUntil());
	}

	private OutboxCallbackClient newClient(HttpClient httpClient, OutboxCallbackSettings settings) {
		return new OutboxCallbackClient(httpClient, settings, objectMapper, 5L, 60L);
	}

	private void assertError(Runnable action, String expectedCode) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(OutboxDeliveryException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo(expectedCode));
	}

	private static Stream<Arguments> communicationFailures() {
		return Stream.of(Arguments.of(new HttpTimeoutException("테스트 타임아웃"), "CALLBACK_TIMEOUT"),
			Arguments.of(new IOException("테스트 통신 오류"), "CALLBACK_IO_ERROR"),
			Arguments.of(new InterruptedException("테스트 작업 중단"), "CALLBACK_INTERRUPTED"));
	}

	private record ReceivedRequest(String method, String path, String authorization, String idempotencyKey,
								   String contentType, String accept, String body) {
		@Override
		public String toString() {
			return "ReceivedRequest[method=" + method + ", path=" + path + "]";
		}
	}
}