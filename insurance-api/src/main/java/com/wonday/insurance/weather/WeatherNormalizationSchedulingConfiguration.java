package com.wonday.insurance.weather;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "insurance.weather.normalization.enabled", havingValue = "true", matchIfMissing = true)
class WeatherNormalizationSchedulingConfiguration {
	@Bean(defaultCandidate = false)
	ThreadPoolTaskScheduler weatherNormalizationTaskScheduler() {
		// 정규화의 DB 대기는 원본 수집·청구 접수·18시 근무 변경 조회의 스레드를 점유하지 않는다.
		var scheduler=new ThreadPoolTaskScheduler();
		scheduler.setPoolSize(1);scheduler.setThreadNamePrefix("weather-normalization-");
		return scheduler;
	}
}
