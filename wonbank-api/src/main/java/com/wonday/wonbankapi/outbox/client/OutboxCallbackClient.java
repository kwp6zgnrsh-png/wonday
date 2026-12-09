package com.wonday.wonbankapi.outbox.client;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.config.OutboxCallbackSettings;
import com.wonday.wonbankapi.outbox.config.OutboxCallbackSettings.CallbackTarget;
import com.wonday.wonbankapi.outbox.dto.ClaimedOutboxEvent;
import com.wonday.wonbankapi.outbox.dto.TransactionSucceededEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.exception.OutboxDeliveryException;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class OutboxCallbackClient {

	private final HttpClient httpClient;
	private final OutboxCallbackSettings settings;
	private final ObjectMapper objectMapper;
	private final Duration requestTimeout;

	public OutboxCallbackClient(@Qualifier("outboxHttpClient") HttpClient httpClient, OutboxCallbackSettings settings,
		ObjectMapper objectMapper,
		@Value("${wonbank.outbox.callback.request-timeout-seconds:5}") long requestTimeoutSeconds,
		@Value("${wonbank.outbox.lease-seconds:60}") long leaseSeconds) {
		if (requestTimeoutSeconds < 1 || requestTimeoutSeconds > 60 || requestTimeoutSeconds >= leaseSeconds) {
			throw new IllegalStateException("외부 통지 요청 제한 시간은 1~60초이며 " + "outbox 처리 기한보다 짧아야 합니다.");
		}

		this.httpClient = httpClient;
		this.settings = settings;
		this.objectMapper = objectMapper;
		this.requestTimeout = Duration.ofSeconds(requestTimeoutSeconds);
	}

	@Transactional(propagation = Propagation.NEVER)
	public void deliver(ClaimedOutboxEvent claimed) {
		Objects.requireNonNull(claimed, "전송할 이벤트가 필요합니다.");

		TransactionSucceededEvent body = readAndValidate(claimed);

		switch (body.clientService()) {
			case WONBANK -> {
				// 일반 이체·모의 충전에는 외부 수신 서버가 없다.
				return;
			}
			case FARM, INSURANCE -> {
				CallbackTarget target = settings.requireTarget(body.clientService());

				send(claimed, target);
			}
		}
	}

	private TransactionSucceededEvent readAndValidate(ClaimedOutboxEvent claimed) {
		TransactionSucceededEvent body;

		try {
			body = objectMapper.readValue(claimed.payload(), TransactionSucceededEvent.class);
		} catch (JacksonException exception) {
			throw new OutboxDeliveryException("INVALID_EVENT_PAYLOAD", "이벤트 본문을 해석할 수 없습니다.", exception);
		}

		if (body == null || !validSchema(body) || !Objects.equals(body.eventRef(), claimed.eventRef())
			|| !OutboxEvent.TRANSACTION_SUCCEEDED.equals(body.eventType()) || !Objects.equals(body.eventType(),
			claimed.eventType()) || body.status() != Status.SUCCEEDED || body.clientService() == null
			|| body.transactionType() == null || body.amount() <= 0 || !("KRW".equals(body.currency()) || ("USD".equals(body.currency()) && body.clientService() == ClientService.WONBANK
                && (body.transactionType() == TransactionType.TRANSFER || body.transactionType() == TransactionType.FX_EXCHANGE)))
			|| body.transactionRef() == null || body.transactionRef().isBlank() || body.businessReference() == null
			|| body.businessReference().isBlank() || body.occurredAt() == null || body.completedAt() == null) {
			throw invalidPayload();
		}

		boolean allowed = switch (body.clientService()) {
			case WONBANK -> body.transactionType() == TransactionType.TRANSFER
				|| body.transactionType() == TransactionType.MOCK_FUNDING || body.transactionType() == TransactionType.FX_EXCHANGE;

			case FARM -> body.transactionType() == TransactionType.SALARY
				|| body.transactionType() == TransactionType.ONE_WON_VERIFICATION;

			case INSURANCE -> body.transactionType() == TransactionType.PREMIUM
				|| body.transactionType() == TransactionType.CLAIM_PAYOUT
				|| body.transactionType() == TransactionType.ONE_WON_VERIFICATION;
		};

		if (!allowed) {
			throw invalidPayload();
		}

		return body;
	}

	private boolean validSchema(TransactionSucceededEvent body) {
		return (body.schemaVersion() == 1 && body.honeyAmount() == 0)
			|| (body.schemaVersion() == 2 && body.clientService() == ClientService.INSURANCE
				&& body.transactionType() == TransactionType.PREMIUM
				&& body.honeyAmount() > 0 && body.honeyAmount() <= body.amount());
	}

	private void send(ClaimedOutboxEvent claimed, CallbackTarget target) {
		HttpRequest request = HttpRequest.newBuilder(target.uri())
			.timeout(requestTimeout)
			.header("Authorization", "Bearer " + target.token())
			.header("Content-Type", "application/json")
			.header("Accept", "application/json")
			.header("Idempotency-Key", claimed.eventRef())
			.POST(HttpRequest.BodyPublishers.ofString(claimed.payload(), StandardCharsets.UTF_8))
			.build();

		CompletableFuture<HttpResponse<Void>> responseFuture = httpClient.sendAsync(request,
			HttpResponse.BodyHandlers.discarding());

		try {
			// 응답 헤더뿐 아니라 본문 수신 완료까지 제한 시간을 적용한다.
			HttpResponse<Void> response = responseFuture.get(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);

			int status = response.statusCode();

			if (status != 200 && status != 204) {
				throw new OutboxDeliveryException("CALLBACK_HTTP_" + status, "외부 서버가 이벤트 수신 완료를 응답하지 않았습니다.");
			}
		} catch (TimeoutException exception) {
			// 대기만 종료하지 않고 원래 HTTP 요청도 취소한다.
			responseFuture.cancel(true);

			throw new OutboxDeliveryException("CALLBACK_TIMEOUT", "외부 통지 응답 제한 시간을 초과했습니다.", exception);
		} catch (InterruptedException exception) {
			responseFuture.cancel(true);
			Thread.currentThread().interrupt();

			throw new OutboxDeliveryException("CALLBACK_INTERRUPTED", "외부 통지 작업이 중단됐습니다.", exception);
		} catch (ExecutionException exception) {
			Throwable cause = exception.getCause();

			if (cause instanceof HttpTimeoutException) {
				throw new OutboxDeliveryException("CALLBACK_TIMEOUT", "외부 통지 응답 제한 시간을 초과했습니다.", cause);
			}

			throw new OutboxDeliveryException("CALLBACK_IO_ERROR", "외부 서버와 통신하지 못했습니다.",
				cause == null ? exception : cause);
		}
	}

	private OutboxDeliveryException invalidPayload() {
		return new OutboxDeliveryException("INVALID_EVENT_PAYLOAD", "이벤트 식별값·거래 정보·수신 서비스가 올바르지 않습니다.");
	}
}