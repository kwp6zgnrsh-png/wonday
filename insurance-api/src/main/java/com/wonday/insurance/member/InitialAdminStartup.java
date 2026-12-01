package com.wonday.insurance.member;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/** Flyway/JPA 준비 뒤, 애플리케이션의 시작 완료 전에 초기 계정을 확인한다. */
@Component
@EnableConfigurationProperties(InitialAdminProperties.class)
@RequiredArgsConstructor
class InitialAdminStartup implements ApplicationRunner {

	private final InitialAdminAccountService accounts;
	private final InitialAdminProperties properties;

	@Override public void run(ApplicationArguments args) {
		accounts.initialize(properties);
	}
}
