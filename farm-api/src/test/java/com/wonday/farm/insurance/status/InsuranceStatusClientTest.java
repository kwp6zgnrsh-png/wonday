package com.wonday.farm.insurance.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLSession;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

// HttpClient는 Mockito 가짜 객체다. BodyHandler는 실제 클라이언트가 넘긴 것을 그대로 사용해
// 4096바이트 제한 구독자를 직접 구동한다. 실제 보험 서버·네트워크·시간 대기는 없다.
@DisplayName("InsuranceStatusClient 농업→보험 내부 상태 조회")
class InsuranceStatusClientTest {
	private static final String BASE = "http://insurance.test:8080";
	private static final String TOKEN = "fake-farm-to-insurance-token";
	private static final String REVERSE_TOKEN = "fake-farm-api-service-token";
	private static final String REMOTE_SECRET = "remote-stack-trace jdbc:mysql://secret";
	private static final String PUBLIC_MESSAGE = "보험 가입 상태를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient http = mock(HttpClient.class);
	private final List<HttpRequest> requests = new ArrayList<>();
	private final AtomicBoolean subscriptionCancelled = new AtomicBoolean();

	@AfterEach
	void clearInterrupt() { Thread.interrupted(); }

	private InsuranceStatusClient client(String base, String token) {
		return new InsuranceStatusClient(http, JSON, base, token);
	}

	private InsuranceStatusClient client() { return client(BASE, TOKEN); }

	/** 실제 BodyHandler에 응답 정보를 넣고, 주어진 청크로 본문을 흘려 보낸 뒤 결과 응답을 돌려준다. */
	@SuppressWarnings("unchecked")
	private void respond(int status, String contentType, byte[]... chunks) {
		when(http.sendAsync(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(invocation -> {
			HttpRequest request = invocation.getArgument(0);
			requests.add(request);
			HttpResponse.BodyHandler<byte[]> handler = invocation.getArgument(1);
			HttpHeaders headers = HttpHeaders.of(contentType == null ? Map.of() : Map.of("Content-Type", List.of(contentType)), (a, b) -> true);
			HttpResponse.BodySubscriber<byte[]> subscriber = handler.apply(new Info(status, headers));
			subscriber.onSubscribe(new Flow.Subscription() {
				@Override public void request(long n) { }
				@Override public void cancel() { subscriptionCancelled.set(true); }
			});
			// 실제 HttpClient는 빈 버퍼로 onNext하지 않는다(JDK 구독자 assert). 빈 본문은 onComplete만 보낸다.
			for (byte[] chunk : chunks) if (chunk.length > 0) subscriber.onNext(List.of(ByteBuffer.wrap(chunk)));
			subscriber.onComplete();
			return subscriber.getBody().toCompletableFuture()
				.thenApply(body -> (HttpResponse<byte[]>) new Response(request, status, headers, body));
		});
	}

	private void respondJson(String body) {
		respond(200, "application/json", body.getBytes(StandardCharsets.UTF_8));
	}

	private void expectUnavailable(InsuranceStatusClient target) {
		assertThatThrownBy(() -> target.find(7L))
			.isInstanceOf(InsuranceStatusException.class)
			.hasMessage(PUBLIC_MESSAGE)
			.hasNoCause()
			.satisfies(error -> assertThat(error.getMessage()).doesNotContain(TOKEN, REMOTE_SECRET, "Bearer"));
	}

	@Nested
	@DisplayName("요청 형식")
	class RequestShape {
		@Test
		@DisplayName("정확한 내부 경로·GET·Accept JSON·농업→보험 Bearer 토큰, Cookie·반대 방향 토큰 없음, 3초 제한")
		void exactRequest() {
			respondJson("{\"status\":\"INSURED\"}");

			assertThat(client().find(7L)).isEqualTo(InsuranceEnrollmentStatus.INSURED);
			assertThat(requests).hasSize(1);
			HttpRequest request = requests.getFirst();
			assertThat(request.uri()).isEqualTo(URI.create(BASE + "/api/internal/farm/workers/7/insurance-status"));
			assertThat(request.method()).isEqualTo("GET");
			assertThat(request.headers().allValues("Authorization")).containsExactly("Bearer " + TOKEN);
			assertThat(request.headers().allValues("Accept")).containsExactly("application/json");
			assertThat(request.headers().map().keySet()).allSatisfy(name ->
				assertThat(name).isIn("Authorization", "Accept"));
			assertThat(request.headers().firstValue("Cookie")).isEmpty();
			assertThat(request.headers().map().toString()).doesNotContain(REVERSE_TOKEN);
			assertThat(request.timeout()).contains(Duration.ofSeconds(3));
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {"http://insurance.test:8080/", "https://insurance.test"})
		@DisplayName("끝 슬래시·https 기본 주소도 같은 내부 경로로 결합")
		void baseVariants(String base) {
			respondJson("{\"status\":\"NOT_INSURED\"}");

			assertThat(client(base, TOKEN).find(42L)).isEqualTo(InsuranceEnrollmentStatus.NOT_INSURED);
			assertThat(requests.getFirst().uri().getPath()).isEqualTo("/api/internal/farm/workers/42/insurance-status");
			assertThat(requests.getFirst().uri().getHost()).isEqualTo("insurance.test");
		}
	}

	@Nested
	@DisplayName("정상 응답 해석")
	class Parse {
		@ParameterizedTest(name = "{0}")
		@EnumSource(InsuranceEnrollmentStatus.class)
		@DisplayName("세 가지 status를 각각 그대로 해석")
		void eachStatus(InsuranceEnrollmentStatus status) {
			respondJson("{\"status\":\"" + status.name() + "\"}");
			assertThat(client().find(7L)).isEqualTo(status);
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {"application/json; charset=UTF-8", "APPLICATION/JSON", " application/json ;charset=utf-8"})
		@DisplayName("JSON Content-Type의 대소문자·charset 파라미터 허용")
		void contentTypeVariants(String contentType) {
			respond(200, contentType, "{\"status\":\"LINK_REQUIRED\"}".getBytes(StandardCharsets.UTF_8));
			assertThat(client().find(7L)).isEqualTo(InsuranceEnrollmentStatus.LINK_REQUIRED);
		}
	}

	@Nested
	@DisplayName("설정·입력 거절 (원격 호출 없음)")
	class Configuration {
		@ParameterizedTest(name = "[{index}] \"{0}\"")
		@ValueSource(strings = {"", "   ", "fake token", "fake\ttoken", "fake\ntoken", "fake-tökén", "fake\u007Ftoken"})
		@DisplayName("토큰 공백·제어·비ASCII 문자 거절")
		void invalidToken(String token) {
			expectUnavailable(client(BASE, token));
			verifyNoInteractions(http);
		}

		@Test
		@DisplayName("토큰 누락(null)·4096자 초과 거절, 4096자는 허용")
		void tokenNullAndLength() {
			expectUnavailable(client(BASE, null));
			expectUnavailable(client(BASE, "a".repeat(4097)));
			verifyNoInteractions(http);

			respondJson("{\"status\":\"INSURED\"}");
			assertThat(client(BASE, "a".repeat(4096)).find(7L)).isEqualTo(InsuranceEnrollmentStatus.INSURED);
		}

		@ParameterizedTest(name = "workerId={0}")
		@ValueSource(longs = {0L, -1L})
		@DisplayName("유효하지 않은 근로자 ID 거절")
		void invalidWorker(long workerId) {
			assertThatThrownBy(() -> client().find(workerId)).isInstanceOf(InsuranceStatusException.class);
			verifyNoInteractions(http);
		}

		@ParameterizedTest(name = "[{index}] {0}")
		@ValueSource(strings = {"", "insurance.test:8080", "ftp://insurance.test", "file:///etc/passwd",
			"http://user:pw@insurance.test", "http://insurance.test?x=1", "http://insurance.test#frag",
			"http://insurance.test/prefix", "http://insurance.test/api/", "http:///no-host", "http://bad host", "mailto:a@b.c"})
		@DisplayName("잘못된 주소·scheme·userinfo·query·fragment·추가 경로 거절")
		void invalidBaseUrl(String base) {
			expectUnavailable(client(base, TOKEN));
			verifyNoInteractions(http);
		}
	}

	@Nested
	@DisplayName("응답 계약 위반 거절 (NOT_INSURED로 바꾸지 않음)")
	class Contract {
		@ParameterizedTest(name = "HTTP {0}")
		@ValueSource(ints = {201, 204, 301, 302, 400, 401, 403, 404, 409, 500, 502, 503})
		@DisplayName("200 이외 상태 거절")
		void nonOkStatus(int status) {
			respond(status, "application/json", "{\"status\":\"NOT_INSURED\"}".getBytes(StandardCharsets.UTF_8));
			expectUnavailable(client());
		}

		@ParameterizedTest(name = "[{index}] {0}")
		@ValueSource(strings = {"text/html", "text/plain", "application/problem+json", "application/jsonx", "application/xml",
			"text/plain; application/json"})
		@DisplayName("JSON이 아닌 Content-Type 거절")
		void wrongContentType(String contentType) {
			respond(200, contentType, "{\"status\":\"INSURED\"}".getBytes(StandardCharsets.UTF_8));
			expectUnavailable(client());
		}

		@Test
		@DisplayName("Content-Type 누락 거절")
		void missingContentType() {
			respond(200, null, "{\"status\":\"INSURED\"}".getBytes(StandardCharsets.UTF_8));
			expectUnavailable(client());
		}

		@ParameterizedTest(name = "[{index}] {0}")
		@ValueSource(strings = {"", "not json", "{", "[]", "null", "\"INSURED\"", "{}", "{\"status\":null}", "{\"status\":1}",
			"{\"status\":true}", "{\"status\":{}}", "{\"status\":\"insured\"}", "{\"status\":\"UNKNOWN\"}", "{\"status\":\"\"}",
			"{\"Status\":\"INSURED\"}", "{\"status\":\"INSURED\",\"workerId\":7}", "{\"status\":\"NOT_INSURED\",\"reason\":null}"})
		@DisplayName("잘못된 JSON·객체 아님·status 누락/형식/값 오류·추가 필드 거절")
		void invalidBody(String body) {
			respondJson(body);
			expectUnavailable(client());
		}
	}

	@Nested
	@DisplayName("본문 4096바이트 제한")
	class BodyLimit {
		private byte[] padded(int size) {
			String json = "{\"status\":\"INSURED\"}";
			return (json + " ".repeat(size - json.length())).getBytes(StandardCharsets.US_ASCII);
		}

		@Test
		@DisplayName("정확히 4096바이트는 허용, 구독 취소 없음")
		void exactLimit() {
			respond(200, "application/json", padded(4096));
			assertThat(client().find(7L)).isEqualTo(InsuranceEnrollmentStatus.INSURED);
			assertThat(subscriptionCancelled).isFalse();
		}

		@Test
		@DisplayName("4097바이트는 구독 취소 후 거절")
		void overLimit() {
			respond(200, "application/json", padded(4097));
			expectUnavailable(client());
			assertThat(subscriptionCancelled).isTrue();
		}

		@Test
		@DisplayName("여러 청크 누적이 4096을 넘으면 취소하고 이후 청크는 무시")
		void chunkedOverLimit() {
			byte[] all = padded(6000);
			respond(200, "application/json", Arrays.copyOfRange(all, 0, 3000), Arrays.copyOfRange(all, 3000, 4500),
				Arrays.copyOfRange(all, 4500, 6000));
			expectUnavailable(client());
			assertThat(subscriptionCancelled).isTrue();
		}

		@Test
		@DisplayName("큰 오류 본문(5xx)도 누적하지 않고 거절")
		void largeErrorBody() {
			respond(503, "text/html", (REMOTE_SECRET + "x".repeat(10_000)).getBytes(StandardCharsets.UTF_8));
			expectUnavailable(client());
			assertThat(subscriptionCancelled).isTrue();
		}
	}

	@Nested
	@DisplayName("통신 실패·시간 초과·인터럽트")
	class Failures {
		@Test
		@DisplayName("연결 실패(failed future)는 원격 메시지 없이 거절")
		void connectFailure() {
			when(http.sendAsync(any(), any())).thenReturn(CompletableFuture.failedFuture(new ConnectException(REMOTE_SECRET)));
			expectUnavailable(client());
		}

		@Test
		@DisplayName("sendAsync 즉시 예외도 거절")
		void sendThrows() {
			when(http.sendAsync(any(), any())).thenThrow(new IllegalArgumentException(REMOTE_SECRET));
			expectUnavailable(client());
		}

		@Test
		@DisplayName("본문 수신 중 오류는 거절")
		@SuppressWarnings("unchecked")
		void bodyReceiveFailure() {
			when(http.sendAsync(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(invocation -> {
				HttpResponse.BodyHandler<byte[]> handler = invocation.getArgument(1);
				HttpHeaders headers = HttpHeaders.of(Map.of("Content-Type", List.of("application/json")), (a, b) -> true);
				var subscriber = handler.apply(new Info(200, headers));
				subscriber.onSubscribe(new Flow.Subscription() {
					@Override public void request(long n) { }
					@Override public void cancel() { }
				});
				subscriber.onNext(List.of(ByteBuffer.wrap("{\"status\":".getBytes(StandardCharsets.UTF_8))));
				subscriber.onError(new IOException(REMOTE_SECRET));
				return subscriber.getBody().toCompletableFuture()
					.thenApply(body -> (HttpResponse<byte[]>) new Response(invocation.getArgument(0), 200, headers, body));
			});
			expectUnavailable(client());
		}

		@Test
		@DisplayName("3초 시간 초과: 대기 요청을 cancel(true)로 취소하고 거절 (실제 대기 없음)")
		void timeout() {
			ControlledFuture pending = new ControlledFuture(new TimeoutException());
			when(http.sendAsync(any(), any())).thenReturn((CompletableFuture) pending);

			long started = System.nanoTime();
			expectUnavailable(client());
			assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
			assertThat(pending.timeout).isEqualTo(3L);
			assertThat(pending.unit).isEqualTo(TimeUnit.SECONDS);
			assertThat(pending.cancelCalls.get()).isEqualTo(1);
			assertThat(pending.mayInterrupt).isTrue();
		}

		@Test
		@DisplayName("인터럽트: 대기 요청 취소, 인터럽트 상태 복원, 거절")
		void interrupted() {
			ControlledFuture pending = new ControlledFuture(new InterruptedException());
			when(http.sendAsync(any(), any())).thenReturn((CompletableFuture) pending);

			expectUnavailable(client());
			assertThat(Thread.currentThread().isInterrupted()).isTrue();
			assertThat(pending.cancelCalls.get()).isEqualTo(1);
			assertThat(Thread.interrupted()).isTrue();
		}
	}

	/** get(timeout)에서 지정한 예외를 즉시 던지는 가짜 대기 요청. */
	private static final class ControlledFuture extends CompletableFuture<HttpResponse<byte[]>> {
		private final Exception failure;
		private final AtomicInteger cancelCalls = new AtomicInteger();
		private volatile long timeout;
		private volatile TimeUnit unit;
		private volatile boolean mayInterrupt;

		ControlledFuture(Exception failure) { this.failure = failure; }

		@Override
		public HttpResponse<byte[]> get(long timeout, TimeUnit unit) throws InterruptedException, TimeoutException {
			this.timeout = timeout;
			this.unit = unit;
			if (failure instanceof InterruptedException interrupted) throw interrupted;
			throw (TimeoutException) failure;
		}

		@Override
		public boolean cancel(boolean mayInterruptIfRunning) {
			cancelCalls.incrementAndGet();
			mayInterrupt = mayInterruptIfRunning;
			return super.cancel(mayInterruptIfRunning);
		}
	}

	private record Info(int statusCode, HttpHeaders headers) implements HttpResponse.ResponseInfo {
		@Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
	}

	private record Response(HttpRequest request, int statusCode, HttpHeaders headers, byte[] body) implements HttpResponse<byte[]> {
		@Override public Optional<HttpResponse<byte[]>> previousResponse() { return Optional.empty(); }
		@Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
		@Override public URI uri() { return request.uri(); }
		@Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
	}
}
