package com.wonday.insurance.payout;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class InsurancePayoutSchedulingConfiguration {

	@Bean(defaultCandidate = false)
	@ConditionalOnProperty(name = {"insurance.payout.recovery-enabled",
		"insurance.wonbank.enabled"}, havingValue = "true")
	ThreadPoolTaskScheduler insurancePayoutScheduler() {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

		scheduler.setPoolSize(1);
		scheduler.setThreadNamePrefix("insurance-payout-");
		scheduler.setRemoveOnCancelPolicy(true);
		scheduler.setWaitForTasksToCompleteOnShutdown(false);
		scheduler.setAwaitTerminationSeconds(10);

		return scheduler;
	}
}