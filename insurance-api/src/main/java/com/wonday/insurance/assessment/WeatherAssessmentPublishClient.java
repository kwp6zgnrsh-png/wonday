package com.wonday.insurance.assessment;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@Component
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentPublishClient {

	private final RabbitTemplate rabbitTemplate;
	private final ExecutorService executor;
	private final ObjectMapper objectMapper;
	private final long publishTimeoutMillis;

	WeatherAssessmentPublishClient(RabbitTemplate rabbitTemplate,
		@Qualifier("weatherAssessmentPublisherExecutor") ExecutorService executor, ObjectMapper objectMapper,
		@Value("${insurance.assessment.outbox.publish-timeout-seconds:5}") long publishTimeoutSeconds,
		@Value("${insurance.assessment.outbox.lease-seconds:60}") long leaseSeconds) {
		if (publishTimeoutSeconds < 1 || publishTimeoutSeconds > 60 || publishTimeoutSeconds >= leaseSeconds) {
			throw new IllegalStateException("발행 제한 시간은 1~60초이며 작업 점유 기한보다 짧아야 합니다.");
		}

		if (!rabbitTemplate.getConnectionFactory().isPublisherConfirms() || !rabbitTemplate.getConnectionFactory()
			.isPublisherReturns() || rabbitTemplate.isChannelTransacted()) {
			throw new IllegalStateException("발행 확인·반환을 활성화하고 RabbitTemplate의 채널 트랜잭션은 꺼야 합니다.");
		}

		this.rabbitTemplate = rabbitTemplate;
		this.executor = executor;
		this.objectMapper = objectMapper;
		this.publishTimeoutMillis = TimeUnit.SECONDS.toMillis(publishTimeoutSeconds);
	}

	@Transactional(propagation = Propagation.NEVER)
	public void publish(ClaimedWeatherAssessmentOutbox claimed) {
		Objects.requireNonNull(claimed, "선점 결과가 필요합니다.");

		String requestId = readRequestId(claimed.payloadJson());
		Message message = message(claimed, requestId);

		if (!Boolean.TRUE.equals(rabbitTemplate.isMandatoryFor(message))) {
			throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_CONFIG_INVALID",
				"발행 메시지의 mandatory 설정이 필요합니다.");
		}

		// 브로커 확인 식별자는 발행 시도마다 달라야 한다.
		// 워커의 중복 처리 키인 message_id는 아래에서 requestId로 유지한다.
		CorrelationData correlation = new CorrelationData(claimed.lockToken());

		Future<CorrelationData.Confirm> publishing;

		try {
			publishing = executor.submit(() -> {
				if (Thread.currentThread().isInterrupted()) {
					throw new InterruptedException("발행 시작 전에 작업이 중단됐습니다.");
				}

				rabbitTemplate.send(WeatherAssessmentMessaging.EXCHANGE, WeatherAssessmentMessaging.REQUEST_ROUTING_KEY,
					message, correlation);

				return correlation.getFuture().get(publishTimeoutMillis, TimeUnit.MILLISECONDS);
			});
		} catch (RejectedExecutionException exception) {
			throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_BUSY", "발행 실행기에 여유가 없습니다.", exception);
		}

		try {
			// 전송 작업과 브로커 확인 대기를 합쳐 제한 시간을 적용한다.
			CorrelationData.Confirm confirm = publishing.get(publishTimeoutMillis, TimeUnit.MILLISECONDS);

			if (correlation.getReturned() != null) {
				throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_RETURNED",
					"발행 메시지가 대상 큐로 라우팅되지 않았습니다.");
			}

			if (!confirm.ack()) {
				throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_NACK", "브로커가 메시지 발행을 승인하지 않았습니다.");
			}
		} catch (TimeoutException exception) {
			publishing.cancel(true);

			throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_TIMEOUT", "메시지 발행 제한 시간을 초과했습니다.",
				exception);
		} catch (InterruptedException exception) {
			publishing.cancel(true);
			Thread.currentThread().interrupt();

			throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_INTERRUPTED", "메시지 발행 작업이 중단됐습니다.",
				exception);
		} catch (ExecutionException exception) {
			Throwable cause = exception.getCause();

			if (cause instanceof TimeoutException) {
				throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_TIMEOUT", "브로커 발행 확인 제한 시간을 초과했습니다.",
					cause);
			}

			if (cause instanceof AmqpException) {
				throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_FAILED", "RabbitMQ 메시지 발행에 실패했습니다.",
					cause);
			}

			throw new WeatherAssessmentPublishException("ASSESSMENT_PUBLISH_FAILED", "메시지 발행 작업을 완료하지 못했습니다.",
				cause == null ? exception : cause);
		}
	}

	private Message message(ClaimedWeatherAssessmentOutbox claimed, String requestId) {
		MessageProperties properties = new MessageProperties();

		properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
		properties.setContentEncoding(StandardCharsets.UTF_8.name());
		properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);

		properties.setMessageId(requestId);
		properties.setCorrelationId(requestId);
		properties.setType(WeatherAssessmentMessaging.REQUEST_TYPE);

		properties.setHeader("schema_version", WeatherAssessmentMessaging.SCHEMA_VERSION);

		// outbox 발행 재시도 횟수와 Python 계산 재시도 횟수는 별개다.
		properties.setHeader("x-attempt", 1);

		return new Message(claimed.payloadJson().getBytes(StandardCharsets.UTF_8), properties);
	}

	private String readRequestId(String payload) {
		JsonNode body;

		try {
			body = objectMapper.readTree(payload);
		} catch (JacksonException exception) {
			throw new WeatherAssessmentPublishException("INVALID_ASSESSMENT_MESSAGE", "계산 요청 JSON을 해석할 수 없습니다.",
				exception);
		}

		if (body == null || !body.isObject()) {
			throw invalidMessage();
		}

		JsonNode schema = body.get("schema_version");
		JsonNode requestId = body.get("request_id");
		JsonNode claimCaseId = body.get("claim_case_id");

		if (schema == null || !schema.isString() || !WeatherAssessmentMessaging.SCHEMA_VERSION.equals(schema.asString())
			|| requestId == null || !requestId.isString() || !requestId.asString().matches("[\\x21-\\x7E]{1,200}")
			|| claimCaseId == null || !claimCaseId.isIntegralNumber() || !claimCaseId.canConvertToLong()
			|| claimCaseId.longValue() <= 0) {
			throw invalidMessage();
		}

		return requestId.asString();
	}

	private WeatherAssessmentPublishException invalidMessage() {
		return new WeatherAssessmentPublishException("INVALID_ASSESSMENT_MESSAGE",
			"계산 요청의 스키마·요청 ID·청구 ID가 올바르지 않습니다.");
	}
}