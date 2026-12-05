package com.wonday.insurance.assessment;

import static com.wonday.insurance.assessment.WeatherAssessmentMessaging.*;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
public class WeatherAssessmentRabbitConfig {

	@Bean
	public Declarables weatherAssessmentTopology() {
		DirectExchange exchange = new DirectExchange(EXCHANGE, true, false);

		DirectExchange deadLetterExchange = new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);

		Queue requestQueue = QueueBuilder.durable(REQUEST_QUEUE)
			.deadLetterExchange(DEAD_LETTER_EXCHANGE)
			.deadLetterRoutingKey(REQUEST_DEAD_ROUTING_KEY)
			.build();

		Queue resultQueue = QueueBuilder.durable(RESULT_QUEUE)
			.deadLetterExchange(DEAD_LETTER_EXCHANGE)
			.deadLetterRoutingKey(RESULT_DEAD_ROUTING_KEY)
			.build();

		Queue requestRetry5sQueue = QueueBuilder.durable(REQUEST_RETRY_5S_QUEUE)
			.ttl(5_000)
			.deadLetterExchange(EXCHANGE)
			.deadLetterRoutingKey(REQUEST_ROUTING_KEY)
			.build();

		Queue requestRetry30sQueue = QueueBuilder.durable(REQUEST_RETRY_30S_QUEUE)
			.ttl(30_000)
			.deadLetterExchange(EXCHANGE)
			.deadLetterRoutingKey(REQUEST_ROUTING_KEY)
			.build();

		Queue requestDeadQueue = QueueBuilder.durable(REQUEST_DEAD_QUEUE).build();

		Queue resultDeadQueue = QueueBuilder.durable(RESULT_DEAD_QUEUE).build();

		return new Declarables(exchange, deadLetterExchange, requestQueue, resultQueue, requestRetry5sQueue,
			requestRetry30sQueue, requestDeadQueue, resultDeadQueue,

			BindingBuilder.bind(requestQueue).to(exchange).with(REQUEST_ROUTING_KEY),

			BindingBuilder.bind(resultQueue).to(exchange).with(RESULT_ROUTING_KEY),

			BindingBuilder.bind(requestRetry5sQueue).to(exchange).with(REQUEST_RETRY_5S_ROUTING_KEY),

			BindingBuilder.bind(requestRetry30sQueue).to(exchange).with(REQUEST_RETRY_30S_ROUTING_KEY),

			BindingBuilder.bind(requestDeadQueue).to(deadLetterExchange).with(REQUEST_DEAD_ROUTING_KEY),

			BindingBuilder.bind(resultDeadQueue).to(deadLetterExchange).with(RESULT_DEAD_ROUTING_KEY));
	}

	@Bean(destroyMethod = "shutdownNow")
	public ExecutorService weatherAssessmentPublisherExecutor() {
		return new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS, new SynchronousQueue<>(),
			Thread.ofPlatform().name("assessment-publish-", 0).factory(), new ThreadPoolExecutor.AbortPolicy());
	}
}