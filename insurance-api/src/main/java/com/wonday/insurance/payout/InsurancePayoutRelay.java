package com.wonday.insurance.payout;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = {"insurance.payout.recovery-enabled", "insurance.wonbank.enabled"}, havingValue = "true")
class InsurancePayoutRelay {

	private final InsurancePayoutBatchService batches;

	@Scheduled(scheduler = "insurancePayoutScheduler", initialDelayString = "${insurance.payout.initial-delay-ms:10000}", fixedDelayString = "${insurance.payout.delay-ms:30000}")
	public void run() {
		if (Thread.currentThread().isInterrupted()) {
			return;
		}

		try {
			batches.process();
		} catch (RuntimeException exception) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			log.warn("보험금 지급 복구 배치 실행 실패: 예외유형={}", exception.getClass().getSimpleName());
		}
	}
}