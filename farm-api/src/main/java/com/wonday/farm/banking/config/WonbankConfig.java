package com.wonday.farm.banking.config;

import java.net.http.HttpClient;
import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WonbankProperties.class)
class WonbankConfig {

	@Bean("farmWonbankHttpClient")
	HttpClient farmWonbankHttpClient(WonbankProperties properties) {
		return HttpClient.newBuilder()
			.connectTimeout(properties.connectTimeout())
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}

	@Bean("farmWonbankClock")
	Clock farmWonbankClock() {
		return Clock.systemUTC();
	}
}