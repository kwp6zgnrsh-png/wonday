package com.wonday.wonbankapi.outbox.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OutboxHttpConfig {

	@Bean(name = "outboxHttpClient", destroyMethod = "close")
	public HttpClient outboxHttpClient(
		@Value("${wonbank.outbox.callback.connect-timeout-seconds:3}") long connectTimeoutSeconds,
		@Value("${wonbank.outbox.callback.request-timeout-seconds:5}") long requestTimeoutSeconds) {
		if (connectTimeoutSeconds < 1 || connectTimeoutSeconds > 30 || connectTimeoutSeconds > requestTimeoutSeconds) {
			throw new IllegalStateException("외부 통지 연결 제한 시간은 1~30초이며 " + "전체 요청 제한 시간 이하여야 합니다.");
		}

		return HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(connectTimeoutSeconds))
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}
}