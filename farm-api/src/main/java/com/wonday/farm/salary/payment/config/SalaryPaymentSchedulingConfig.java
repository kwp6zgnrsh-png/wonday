package com.wonday.farm.salary.payment.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = {"farm.wonbank.enabled",
	"farm.wonbank.salary-payment.background-enabled"}, havingValue = "true")
public class SalaryPaymentSchedulingConfig {

	@Bean(name = "salaryPaymentScheduler", destroyMethod = "shutdown")
	public ThreadPoolTaskScheduler salaryPaymentScheduler() {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

		scheduler.setPoolSize(1);
		scheduler.setThreadNamePrefix("salary-payment-");

		return scheduler;
	}
}