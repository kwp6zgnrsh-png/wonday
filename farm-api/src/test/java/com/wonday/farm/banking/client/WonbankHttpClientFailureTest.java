package com.wonday.farm.banking.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.wonday.farm.banking.config.WonbankProperties;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.exception.WonbankCommunicationException.Reason;

@DisplayName("원뱅킹 HTTP 비동기 요청 취소와 장애 변환 단위 테스트")
class WonbankHttpClientFailureTest {

	private HttpClient transport;
	private WonbankHttpClient client;

	@BeforeEach
	void setUp() {
		transport = mock(HttpClient.class);
		client = new WonbankHttpClient(transport, new WonbankProperties(true, URI.create("http://127.0.0.1:8082"),
			"synthetic-service-token", Duration.ofSeconds(1), Duration.ofMillis(100)));
	}

	@Test
	@DisplayName("비동기 요청 생성 자체가 실패해도 원본 예외와 요청 정보를 노출하지 않는다")
	void sanitizesSynchronousFailure() {
		when(transport.sendAsync(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<byte[]>>any()))
			.thenThrow(new IllegalStateException("private-request-information"));
		assertFailure(Reason.TRANSPORT_ERROR);
		verifySingleAttempt();
	}

	@Test
	@DisplayName("전체 응답 제한 시간이 지나면 실제 비동기 요청을 취소한다")
	void cancelsTimedOutRequest() {
		CompletableFuture<HttpResponse<byte[]>> pending = new CompletableFuture<>();
		stub(pending);
		assertFailure(Reason.TIMEOUT);
		assertThat(pending.isCancelled()).isTrue();
		verifySingleAttempt();
	}

	@Test
	@DisplayName("스레드 중단 시 요청을 취소하고 인터럽트 상태를 복원한다")
	void cancelsInterruptedRequest() {
		CompletableFuture<HttpResponse<byte[]>> pending = new CompletableFuture<>();
		stub(pending);
		Thread.currentThread().interrupt();
		try {
			assertFailure(Reason.INTERRUPTED);
			assertThat(Thread.currentThread().isInterrupted()).isTrue();
			assertThat(pending.isCancelled()).isTrue();
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	@DisplayName("JDK 요청 타임아웃도 시간 초과로 분류한다")
	void translatesJdkTimeout() {
		stub(CompletableFuture.failedFuture(new HttpTimeoutException("private-request-information")));
		assertFailure(Reason.TIMEOUT);
	}

	@Test
	@DisplayName("본문 수신기가 확인한 크기 초과 사유는 전송 오류로 덮어쓰지 않는다")
	void preservesBodyFailureReason() {
		WonbankCommunicationException failure = new WonbankCommunicationException(Reason.RESPONSE_TOO_LARGE);
		stub(CompletableFuture.failedFuture(new IOException("wrapper", failure)));
		assertThatThrownBy(() -> client.get("/api/internal/test")).isSameAs(failure);
	}

	@Test
	@DisplayName("알 수 없는 연결 실패는 원인을 제거한 전송 오류로 변환한다")
	void translatesIoFailure() {
		stub(CompletableFuture.failedFuture(new IOException("private-request-information")));
		assertFailure(Reason.TRANSPORT_ERROR);
	}

	@Test
	@DisplayName("외부에서 취소된 비동기 응답을 성공이나 시간 초과로 취급하지 않는다")
	void translatesExternalCancellation() {
		CompletableFuture<HttpResponse<byte[]>> pending = new CompletableFuture<>();
		pending.cancel(true);
		stub(pending);
		assertFailure(Reason.TRANSPORT_ERROR);
	}

	private void stub(CompletableFuture<HttpResponse<byte[]>> pending) {
		when(transport.sendAsync(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<byte[]>>any()))
			.thenReturn(pending);
	}

	private void verifySingleAttempt() {
		verify(transport).sendAsync(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<byte[]>>any());
		verifyNoMoreInteractions(transport);
	}

	private void assertFailure(Reason expected) {
		assertThatThrownBy(() -> client.get("/api/internal/test"))
			.isInstanceOfSatisfying(WonbankCommunicationException.class, error -> {
				assertThat(error.getReason()).isEqualTo(expected);
				assertThat(error.getCause()).isNull();
				assertThat(error.getMessage()).doesNotContain("private-request-information", "synthetic-service-token");
			});
	}
}
