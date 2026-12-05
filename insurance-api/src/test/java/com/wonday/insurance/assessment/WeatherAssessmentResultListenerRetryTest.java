package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

import org.aopalliance.aop.Advice;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

/* kwp6zgnrsh */
@DisplayName("기상 계산 결과 수신부 재시도 단위 테스트")
class WeatherAssessmentResultListenerRetryTest {

	private SimpleMessageListenerContainer container;
	private MethodInterceptor retry;
	private MethodInvocation invocation;

	@BeforeEach
	void setUp() {
		ConnectionFactory connectionFactory = mock(ConnectionFactory.class);

		WeatherAssessmentResultListenerConfig config = new WeatherAssessmentResultListenerConfig();

		SimpleRabbitListenerContainerFactory factory = config.weatherAssessmentResultListenerContainerFactory(
			connectionFactory);

		// 컨테이너를 생성만 하고 시작하지 않는다.
		// 실제 RabbitMQ 연결은 발생하지 않는다.
		container = factory.createListenerContainer(null);

		Advice[] adviceChain = Objects.requireNonNull(
			ReflectionTestUtils.<Advice[]>invokeMethod(container, "getAdviceChain"));

		assertThat(adviceChain).hasSize(1);
		assertThat(adviceChain[0]).isInstanceOf(MethodInterceptor.class);

		retry = (MethodInterceptor)adviceChain[0];

		MessageProperties properties = new MessageProperties();
		properties.setMessageId("assessment-result-test");

		Message message = new Message("{}".getBytes(StandardCharsets.UTF_8), properties);

		invocation = mock(MethodInvocation.class);

		// 실제 컨테이너의 advice는 [Channel, Message] 인자를 받는다.
		when(invocation.getArguments()).thenReturn(new Object[] {null, message});
	}

	@Test
	@DisplayName("정상 반환 후 ACK하고 실패 메시지를 즉시 재큐잉하지 않도록 설정한다")
	void configureAcknowledgementAndRequeuePolicy() {
		assertThat(container.getAcknowledgeMode()).isEqualTo(AcknowledgeMode.AUTO);

		assertThat(container.isChannelTransacted()).isFalse();

		Boolean requeueRejected = ReflectionTestUtils.invokeMethod(container, "isDefaultRequeueRejected");

		assertThat(requeueRejected).isFalse();
	}

	@Test
	@DisplayName("처음 성공하면 한 번만 실행한다")
	void successfulInvocationRunsOnce() throws Throwable {
		when(invocation.proceed()).thenReturn(null);

		Object result = retry.invoke(invocation);

		assertThat(result).isNull();
		verify(invocation, times(1)).proceed();
	}

	@Test
	@DisplayName("일시적인 잠금 오류 후 성공하면 재시도를 종료한다")
	void stopRetryAfterSuccess() throws Throwable {
		when(invocation.proceed()).thenThrow(new CannotAcquireLockException("테스트용 잠금 경합")).thenReturn(null);

		Object result = retry.invoke(invocation);

		assertThat(result).isNull();
		verify(invocation, times(2)).proceed();
	}

	@Test
	@DisplayName("계속되는 DB 연결 오류는 총 세 번 실행한 뒤 재큐잉 없이 거절한다")
	void rejectAfterDatabaseRetryExhausted() throws Throwable {
		when(invocation.proceed()).thenThrow(new DataAccessResourceFailureException("테스트용 DB 연결 실패"));

		assertThatThrownBy(() -> retry.invoke(invocation)).hasCauseInstanceOf(AmqpRejectAndDontRequeueException.class);

		verify(invocation, times(3)).proceed();
	}

	@Test
	@DisplayName("다른 예외 안에 감싸진 일시적 DB 오류도 재시도한다")
	void retryWrappedDatabaseFailure() throws Throwable {
		RuntimeException wrapped = new RuntimeException("수신 처리 중 발생한 예외", new CannotAcquireLockException("테스트용 잠금 경합"));

		when(invocation.proceed()).thenThrow(wrapped).thenReturn(null);

		Object result = retry.invoke(invocation);

		assertThat(result).isNull();
		verify(invocation, times(2)).proceed();
	}

	@Test
	@DisplayName("잘못된 결과 메시지는 재시도 없이 거절한다")
	void rejectInvalidResultWithoutRetry() throws Throwable {
		when(invocation.proceed()).thenThrow(
			new WeatherAssessmentResultException("INVALID_ASSESSMENT_RESULT", "테스트용 잘못된 결과"));

		assertThatThrownBy(() -> retry.invoke(invocation)).hasCauseInstanceOf(AmqpRejectAndDontRequeueException.class);

		verify(invocation, times(1)).proceed();
	}

	@Test
	@DisplayName("감싸진 결과 검증 오류도 재시도하지 않는다")
	void rejectWrappedInvalidResultWithoutRetry() throws Throwable {
		RuntimeException wrapped = new RuntimeException("수신 처리 중 발생한 예외",
			new WeatherAssessmentResultException("ASSESSMENT_RESULT_CONFLICT", "테스트용 결과 충돌"));

		when(invocation.proceed()).thenThrow(wrapped);

		assertThatThrownBy(() -> retry.invoke(invocation)).hasCauseInstanceOf(AmqpRejectAndDontRequeueException.class);

		verify(invocation, times(1)).proceed();
	}

	@Test
	@DisplayName("재시도 대상으로 지정하지 않은 오류는 한 번만 실행한다")
	void rejectUnexpectedFailureWithoutRetry() throws Throwable {
		when(invocation.proceed()).thenThrow(new IllegalStateException("테스트용 저장 데이터 불일치"));

		assertThatThrownBy(() -> retry.invoke(invocation)).hasCauseInstanceOf(AmqpRejectAndDontRequeueException.class);

		verify(invocation, times(1)).proceed();
	}
}