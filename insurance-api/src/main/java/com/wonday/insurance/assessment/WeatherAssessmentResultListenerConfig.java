package com.wonday.insurance.assessment;

import java.time.Duration;

import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;

/* kwp6zgnrsh */
@EnableRabbit
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentResultListenerConfig {

	@Bean
	public SimpleRabbitListenerContainerFactory weatherAssessmentResultListenerContainerFactory(
		ConnectionFactory connectionFactory) {
		RetryPolicy retryPolicy = RetryPolicy.builder()
			.maxRetries(2)
			.delay(Duration.ofSeconds(1))
			.multiplier(2.0)
			.maxDelay(Duration.ofSeconds(2))
			.includes(TransientDataAccessException.class, RecoverableDataAccessException.class,
				DataAccessResourceFailureException.class, CannotCreateTransactionException.class)
			.excludes(WeatherAssessmentResultException.class)
			.build();

		SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();

		factory.setConnectionFactory(connectionFactory);

		// Listener가 정상 반환한 뒤 컨테이너가 ACK한다.
		factory.setAcknowledgeMode(AcknowledgeMode.AUTO);

		// 재시도 없이 즉시 재수신되는 무한 반복을 방지한다.
		factory.setDefaultRequeueRejected(false);

		factory.setConcurrentConsumers(2);
		factory.setMaxConcurrentConsumers(2);
		factory.setPrefetchCount(1);

		// DB 트랜잭션은 ResultProcessor가 별도로 관리한다.
		factory.setChannelTransacted(false);

		factory.setAdviceChain(RetryInterceptorBuilder.stateless()
			.retryPolicy(retryPolicy)
			.recoverer(new RejectAndDontRequeueRecoverer())
			.build());

		return factory;
	}
}