package com.wonday.insurance.banking;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankCommunicationException.Reason;

/* kwp6zgnrsh */
@Component
public class WonbankHttpClient {

	private static final int MAX_RESPONSE_BYTES = 1_000_000;

	private final HttpClient http;
	private final WonbankProperties properties;

	WonbankHttpClient(@Qualifier("wonbankJdkHttpClient") HttpClient http, WonbankProperties properties) {
		this.http = http;
		this.properties = properties;
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankHttpResponse get(String path) {
		requireEnabled();

		HttpRequest request = requestBuilder(path).GET().build();

		return send(request);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankHttpResponse post(String path, String jsonBody) {
		requireEnabled();

		Objects.requireNonNull(jsonBody, "원뱅킹 요청 본문이 필요합니다.");

		HttpRequest request = requestBuilder(path).header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
			.build();

		return send(request);
	}

	private HttpRequest.Builder requestBuilder(String path) {
		return HttpRequest.newBuilder(resolve(path))
			.timeout(properties.responseTimeout())
			.header("Accept", "application/json")
			.header("Authorization", "Bearer " + properties.serviceToken());
	}

	private URI resolve(String path) {
		if (path == null) {
			throw invalidPath();
		}

		URI relative;

		try {
			relative = URI.create(path);
		} catch (IllegalArgumentException exception) {
			throw invalidPath();
		}

		String rawPath = relative.getRawPath();

		if (relative.isAbsolute() || relative.getRawAuthority() != null || relative.getRawFragment() != null
			|| rawPath == null || !rawPath.matches("/api/internal/[A-Za-z0-9/_-]+")) {
			throw invalidPath();
		}

		return properties.baseUrl().resolve(relative);
	}

	private WonbankHttpResponse send(HttpRequest request) {
		CompletableFuture<HttpResponse<byte[]>> pending;

		try {
			pending = http.sendAsync(request, responseInfo -> new LimitedBodySubscriber());
		} catch (RuntimeException exception) {
			// 원본 예외에 요청 주소 등이 포함될 수 있어 전달하지 않는다.
			throw new WonbankCommunicationException(Reason.TRANSPORT_ERROR);
		}

		try {
			// Future는 응답 본문 수신까지 완료되어야 성공한다.
			HttpResponse<byte[]> response = pending.get(properties.responseTimeout().toNanos(), TimeUnit.NANOSECONDS);

			return new WonbankHttpResponse(response.statusCode(), decodeUtf8(response.body()));
		} catch (TimeoutException exception) {
			pending.cancel(true);

			throw new WonbankCommunicationException(Reason.TIMEOUT);
		} catch (InterruptedException exception) {
			pending.cancel(true);
			Thread.currentThread().interrupt();

			throw new WonbankCommunicationException(Reason.INTERRUPTED);
		} catch (ExecutionException exception) {
			pending.cancel(true);

			throw communicationFailure(exception);
		} catch (CancellationException exception) {
			throw new WonbankCommunicationException(Reason.TRANSPORT_ERROR);
		}
	}

	private String decodeUtf8(byte[] body) {
		try {
			return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(body))
				.toString();
		} catch (CharacterCodingException exception) {
			throw new WonbankCommunicationException(Reason.INVALID_RESPONSE);
		}
	}

	private WonbankCommunicationException communicationFailure(Throwable failure) {
		Throwable current = failure;

		while (current != null) {
			if (current instanceof WonbankCommunicationException known) {
				return known;
			}

			if (current instanceof java.net.http.HttpTimeoutException) {
				return new WonbankCommunicationException(Reason.TIMEOUT);
			}

			Throwable next = current.getCause();

			if (next == current) {
				break;
			}

			current = next;
		}

		return new WonbankCommunicationException(Reason.TRANSPORT_ERROR);
	}

	private void requireEnabled() {
		if (!properties.enabled()) {
			throw new WonbankCommunicationException(Reason.NOT_CONFIGURED);
		}
	}

	private IllegalArgumentException invalidPath() {
		return new IllegalArgumentException("지원하지 않는 원뱅킹 내부 API 경로입니다.");
	}

	/* kwp6zgnrsh */
	private static final class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {

		private final CompletableFuture<byte[]> body = new CompletableFuture<>();

		private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

		private Flow.@Nullable Subscription subscription;

		@Override
		public CompletionStage<byte[]> getBody() {
			return body;
		}

		@Override
		public void onSubscribe(Flow.Subscription subscription) {
			if (this.subscription != null) {
				subscription.cancel();
				return;
			}

			this.subscription = subscription;
			subscription.request(1);
		}

		@Override
		public void onNext(List<ByteBuffer> items) {
			if (body.isDone()) {
				return;
			}

			for (ByteBuffer item : items) {
				int remaining = item.remaining();

				if (remaining > MAX_RESPONSE_BYTES - buffer.size()) {
					body.completeExceptionally(new WonbankCommunicationException(Reason.RESPONSE_TOO_LARGE));

					Flow.Subscription current = subscription;

					if (current != null) {
						current.cancel();
					}

					return;
				}

				byte[] bytes = new byte[remaining];
				item.get(bytes);
				buffer.write(bytes, 0, bytes.length);
			}

			Flow.Subscription current = subscription;

			if (current != null) {
				current.request(1);
			}
		}

		@Override
		public void onError(Throwable failure) {
			body.completeExceptionally(new WonbankCommunicationException(Reason.TRANSPORT_ERROR));
		}

		@Override
		public void onComplete() {
			body.complete(buffer.toByteArray());
		}
	}
}