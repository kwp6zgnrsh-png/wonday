package com.wonday.insurance.weather;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "insurance.weather.schedule.enabled", havingValue = "true", matchIfMissing = true)
class WeatherDailySchedulingConfiguration {
	@Bean(defaultCandidate = false)
	ThreadPoolTaskScheduler weatherDailyTaskScheduler() {
		// 관측소별 전날·당일 수집이 오래 걸려도 기존 18시 취소 조회의 스케줄 스레드를 점유하지 않는다.
		var scheduler = new ThreadPoolTaskScheduler();
		scheduler.setPoolSize(1); scheduler.setThreadNamePrefix("weather-daily-");
		return scheduler;
	}
}
