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
@ConditionalOnProperty(name = "insurance.premium.confirmation-enabled", havingValue = "true")
class PremiumPaymentConfirmationRelay {

	private final PremiumPaymentBatchService batches;

	@Scheduled(scheduler = "premiumConfirmationScheduler", initialDelayString = "${insurance.premium.confirmation-initial-delay-ms:10000}", fixedDelayString = "${insurance.premium.confirmation-delay-ms:30000}")
	public void run() {
		if (Thread.currentThread().isInterrupted()) {
			return;
		}

		try {
			batches.processConfirmations();
		} catch (RuntimeException exception) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			log.warn("보험료 거래 확인 배치 실행 실패: 예외유형={}", exception.getClass().getSimpleName());
		}
	}
}