package com.wonday.insurance.banking;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class WonbankCallbackSchedulingConfiguration {

	@Bean(defaultCandidate = false)
	@ConditionalOnProperty(name = "insurance.wonbank.callback-processing-enabled", havingValue = "true")
	ThreadPoolTaskScheduler wonbankCallbackScheduler() {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

		scheduler.setPoolSize(1);
		scheduler.setThreadNamePrefix("wonbank-callback-");
		scheduler.setRemoveOnCancelPolicy(true);
		scheduler.setWaitForTasksToCompleteOnShutdown(false);
		scheduler.setAwaitTerminationSeconds(10);

		return scheduler;
	}
}