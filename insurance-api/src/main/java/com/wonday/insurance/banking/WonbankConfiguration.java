package com.wonday.insurance.banking;

import java.net.http.HttpClient;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WonbankProperties.class)
class WonbankConfiguration {

	@Bean(destroyMethod = "close")
	HttpClient wonbankJdkHttpClient(WonbankProperties properties) {
		return HttpClient.newBuilder()
			.connectTimeout(properties.connectTimeout())
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}
}