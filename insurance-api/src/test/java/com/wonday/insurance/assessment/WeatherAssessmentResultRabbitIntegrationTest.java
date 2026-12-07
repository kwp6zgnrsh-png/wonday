package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.dao.DataAccessResourceFailureException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import com.wonday.insurance.assessment.WeatherAssessmentResultProcessor.ProcessingOutcome;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/* kwp6zgnrsh */
@Tag("integration")
@Testcontainers
@Execution(ExecutionMode.SAME_THREAD)
@DisplayName("기상 계산 결과 RabbitMQ 수신 통합 테스트")
class WeatherAssessmentResultRabbitIntegrationTest {

	private static final String REQUEST_ID = "abcdef01-2345-4678-9abc-0123456789ab";

	// 테스트 클래스 전체에서 컨테이너 하나를 사용한다.
	// 비밀번호는 매 실행 시 생성하며 로컬 env를 읽지 않는다.
	@Container
	private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.3.0").withAdminUser(
		"assessment-test").withAdminPassword(UUID.randomUUID().toString()).withStartupTimeout(Duration.ofSeconds(90));

	private CachingConnectionFactory connectionFactory;
	private RabbitAdmin admin;
	private RabbitTemplate rabbitTemplate;
	private SimpleMessageListenerContainer container;

	private WeatherAssessmentResultProcessor processor;

	private String resultQueue;
	private String deadQueue;
	private String deadExchange;

	@BeforeEach
	void setUp() {
		String suffix = UUID.randomUUID().toString();

		resultQueue = "assessment-test." + suffix + ".result";
		deadQueue = "assessment-test." + suffix + ".dead";
		deadExchange = "assessment-test." + suffix + ".dlx";

		connectionFactory = new CachingConnectionFactory(RABBIT.getHost(), RABBIT.getAmqpPort());

		connectionFactory.setUsername(RABBIT.getAdminUsername());
		connectionFactory.setPassword(RABBIT.getAdminPassword());
		connectionFactory.setVirtualHost("/");
		connectionFactory.setConnectionTimeout(3_000);

		admin = new RabbitAdmin(connectionFactory);
		rabbitTemplate = new RabbitTemplate(connectionFactory);

		DirectExchange exchange = new DirectExchange(deadExchange, true, false);

		Queue dead = QueueBuilder.durable(deadQueue).build();

		Queue result = QueueBuilder.durable(resultQueue)
			.deadLetterExchange(deadExchange)
			.deadLetterRoutingKey("result.dead")
			.build();

		Binding binding = BindingBuilder.bind(dead).to(exchange).with("result.dead");

		admin.declareExchange(exchange);
		admin.declareQueue(dead);
		admin.declareQueue(result);
		admin.declareBinding(binding);

		ObjectMapper objectMapper = JsonMapper.builder().build();

		WeatherAssessmentJson json = new WeatherAssessmentJson(objectMapper);

		WeatherAssessmentResultDecoder decoder = new WeatherAssessmentResultDecoder(objectMapper, json);

		processor = mock(WeatherAssessmentResultProcessor.class);

		WeatherAssessmentResultListener listener = new WeatherAssessmentResultListener(decoder, processor);

		WeatherAssessmentResultListenerConfig config = new WeatherAssessmentResultListenerConfig();

		SimpleRabbitListenerContainerFactory factory = config.weatherAssessmentResultListenerContainerFactory(
			connectionFactory);

		container = factory.createListenerContainer(null);
		container.setQueueNames(resultQueue);
		container.setAutoDeclare(false);

		container.setMessageListener((ChannelAwareMessageListener)(message, channel) -> listener.receive(message));

		container.afterPropertiesSet();
	}

	@AfterEach
	void tearDown() {
		try {
			if (container != null) {
				container.stop();
				container.destroy();
			}
		} finally {
			try {
				if (admin != null) {
					admin.deleteQueue(resultQueue);
					admin.deleteQueue(deadQueue);
					admin.deleteExchange(deadExchange);
				}
			} finally {
				if (connectionFactory != null) {
					connectionFactory.destroy();
				}
			}
		}
	}

	@ParameterizedTest(name = "처리 결과={0}")
	@EnumSource(ProcessingOutcome.class)
	@DisplayName("정상 반환한 메시지는 컨테이너를 중지해도 재전달되지 않는다")
	void acknowledgeSuccessfullyHandledMessage(ProcessingOutcome outcome) throws Exception {
		CountDownLatch handled = new CountDownLatch(1);

		when(processor.process(any(ReceivedWeatherAssessmentResult.class))).thenAnswer(invocation -> {
			handled.countDown();
			return outcome;
		});

		container.start();

		rabbitTemplate.send("", resultQueue, message(validPayload()));

		assertThat(handled.await(10, TimeUnit.SECONDS)).isTrue();

		// 진행 중인 처리가 끝나고 ACK가 전송될 때까지 기다린다.
		// ACK되지 않았다면 종료 후 메시지가 큐로 돌아온다.
		container.stop();

		assertThat(rabbitTemplate.receive(resultQueue)).isNull();
		assertThat(rabbitTemplate.receive(deadQueue)).isNull();

		verify(processor, times(1)).process(any(ReceivedWeatherAssessmentResult.class));
	}

	@Test
	@DisplayName("DB 오류가 계속되면 세 번 시도한 뒤 결과 DLQ로 이동한다")
	void moveToDeadQueueAfterRetryExhausted() {
		when(processor.process(any(ReceivedWeatherAssessmentResult.class))).thenThrow(
			new DataAccessResourceFailureException("테스트용 DB 연결 실패"));

		container.start();

		rabbitTemplate.send("", resultQueue, message(validPayload()));

		Message dead = rabbitTemplate.receive(deadQueue, 15_000);

		assertThat(dead).isNotNull();

		assertDeadLetter(Objects.requireNonNull(dead));

		verify(processor, times(3)).process(any(ReceivedWeatherAssessmentResult.class));

		container.stop();

		assertThat(rabbitTemplate.receive(resultQueue)).isNull();
		assertThat(rabbitTemplate.receive(deadQueue)).isNull();
	}

	@Test
	@DisplayName("잘못된 JSON은 DB 처리 없이 결과 DLQ로 이동한다")
	void moveMalformedJsonToDeadQueue() {
		container.start();

		Message original = message("{");

		rabbitTemplate.send("", resultQueue, original);

		Message dead = rabbitTemplate.receive(deadQueue, 10_000);

		assertThat(dead).isNotNull();

		Message received = Objects.requireNonNull(dead);

		assertThat(received.getBody()).isEqualTo(original.getBody());

		assertDeadLetter(received);

		verify(processor, never()).process(any(ReceivedWeatherAssessmentResult.class));

		container.stop();

		assertThat(rabbitTemplate.receive(resultQueue)).isNull();
		assertThat(rabbitTemplate.receive(deadQueue)).isNull();
	}

	private void assertDeadLetter(Message message) {
		assertThat(message.getMessageProperties().getMessageId()).isEqualTo(REQUEST_ID + ":result:v1");

		Object history = message.getMessageProperties().getHeaders().get("x-death");

		assertThat(history).isInstanceOf(List.class);

		List<?> deaths = (List<?>)history;

		assertThat(deaths).hasSize(1);
		assertThat(deaths.getFirst()).isInstanceOf(Map.class);

		Map<?, ?> death = (Map<?, ?>)deaths.getFirst();

		assertThat(String.valueOf(death.get("queue"))).isEqualTo(resultQueue);

		assertThat(String.valueOf(death.get("reason"))).isEqualTo("rejected");

		assertThat(death.get("count")).isInstanceOf(Number.class);

		Number count = (Number)death.get("count");

		assertThat(count.longValue()).isEqualTo(1);
	}

	private Message message(String payload) {
		MessageProperties properties = new MessageProperties();

		properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
		properties.setContentEncoding(StandardCharsets.UTF_8.name());
		properties.setType(WeatherAssessmentMessaging.RESULT_TYPE);
		properties.setHeader("schema_version", WeatherAssessmentMessaging.SCHEMA_VERSION);
		properties.setCorrelationId(REQUEST_ID);
		properties.setMessageId(REQUEST_ID + ":result:v1");

		return new Message(payload.getBytes(StandardCharsets.UTF_8), properties);
	}

	private String validPayload() {
		return """
			{
			  "request_id": "%s",
			  "claim_case_id": 123,
			  "target_index": "R1",
			  "status": "CALCULATED",
			  "score": 75,
			  "reason": null
			}
			""".formatted(REQUEST_ID);
	}
}