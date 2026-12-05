package com.wonday.insurance.assessment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentOutboxSchedulingConfig {

	@Bean(defaultCandidate = false)
	ThreadPoolTaskScheduler weatherAssessmentOutboxScheduler() {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

		scheduler.setPoolSize(1);
		scheduler.setThreadNamePrefix("assessment-outbox-");
		scheduler.setRemoveOnCancelPolicy(true);
		scheduler.setWaitForTasksToCompleteOnShutdown(false);
		scheduler.setAwaitTerminationSeconds(10);

		return scheduler;
	}
}