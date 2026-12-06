package com.wonday.insurance.banking;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "insurance.wonbank.callback-processing-enabled", havingValue = "true")
class WonbankCallbackRelay {

	private final WonbankCallbackBatchService batches;

	@Scheduled(scheduler = "wonbankCallbackScheduler", initialDelayString = "${insurance.wonbank.callback-initial-delay-ms:10000}", fixedDelayString = "${insurance.wonbank.callback-delay-ms:5000}")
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

			log.warn("원뱅킹 콜백 배치 실행 실패: 예외유형={}", exception.getClass().getSimpleName());
		}
	}
}