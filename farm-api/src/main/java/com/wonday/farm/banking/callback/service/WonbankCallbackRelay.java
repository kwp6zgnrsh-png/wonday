package com.wonday.farm.banking.callback.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/* kwp6zgnrsh */
@Component
@ConditionalOnProperty(name = "farm.wonbank.callback.processing-enabled", havingValue = "true")
public class WonbankCallbackRelay {

	private static final Logger log = LoggerFactory.getLogger(WonbankCallbackRelay.class);

	private final WonbankCallbackBatchService batches;

	public WonbankCallbackRelay(WonbankCallbackBatchService batches) {
		this.batches = batches;
	}

	@Scheduled(scheduler = "wonbankCallbackScheduler", initialDelayString = "${farm.wonbank.callback.initial-delay-ms:10000}", fixedDelayString = "${farm.wonbank.callback.fixed-delay-ms:5000}")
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

			log.warn("원뱅킹 콜백 배치 실행 실패: errorType={}", exception.getClass().getSimpleName());
		}
	}
}