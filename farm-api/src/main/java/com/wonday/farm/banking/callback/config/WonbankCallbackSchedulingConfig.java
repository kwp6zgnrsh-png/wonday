package com.wonday.farm.banking.callback.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "farm.wonbank.callback.processing-enabled", havingValue = "true")
public class WonbankCallbackSchedulingConfig {

	@Bean(name = "wonbankCallbackScheduler", destroyMethod = "shutdown", defaultCandidate = false)
	public ThreadPoolTaskScheduler wonbankCallbackScheduler() {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

		scheduler.setPoolSize(1);
		scheduler.setThreadNamePrefix("wonbank-callback-");
		scheduler.setRemoveOnCancelPolicy(true);
		scheduler.setWaitForTasksToCompleteOnShutdown(false);
		scheduler.setAwaitTerminationSeconds(10);

		return scheduler;
	}
}