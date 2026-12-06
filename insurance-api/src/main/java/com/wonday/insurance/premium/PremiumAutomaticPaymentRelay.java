package com.wonday.insurance.premium;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "insurance.premium.auto-payment-enabled", havingValue = "true")
class PremiumAutomaticPaymentRelay {

	private final PremiumPaymentBatchService batches;

	@Scheduled(scheduler = "premiumAutomaticPaymentScheduler", initialDelayString = "${insurance.premium.auto-payment-initial-delay-ms:10000}", fixedDelayString = "${insurance.premium.auto-payment-delay-ms:60000}")
	public void run() {
		if (Thread.currentThread().isInterrupted()) {
			return;
		}

		try {
			batches.processAutomaticPayments();
		} catch (RuntimeException exception) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			log.warn("보험료 자동출금 배치 실행 실패: 예외유형={}", exception.getClass().getSimpleName());
		}
	}
}