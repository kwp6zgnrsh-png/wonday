package com.wonday.insurance.premium;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class PremiumPaymentSchedulingConfiguration {

	@Bean(defaultCandidate = false)
	@ConditionalOnProperty(name = "insurance.premium.auto-payment-enabled", havingValue = "true")
	ThreadPoolTaskScheduler premiumAutomaticPaymentScheduler() {
		return scheduler("premium-auto-payment-");
	}

	@Bean(defaultCandidate = false)
	@ConditionalOnProperty(name = "insurance.premium.confirmation-enabled", havingValue = "true")
	ThreadPoolTaskScheduler premiumConfirmationScheduler() {
		return scheduler("premium-confirmation-");
	}

	private ThreadPoolTaskScheduler scheduler(String threadNamePrefix) {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

		scheduler.setPoolSize(1);
		scheduler.setThreadNamePrefix(threadNamePrefix);
		scheduler.setRemoveOnCancelPolicy(true);
		scheduler.setWaitForTasksToCompleteOnShutdown(false);
		scheduler.setAwaitTerminationSeconds(10);

		return scheduler;
	}
}