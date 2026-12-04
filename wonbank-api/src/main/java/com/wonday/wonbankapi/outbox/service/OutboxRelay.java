package com.wonday.wonbankapi.outbox.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
@ConditionalOnProperty(name = "wonbank.outbox.enabled", havingValue = "true")
public class OutboxRelay {

	private final OutboxPublisher publisher;
	private final int batchSize;

	public OutboxRelay(OutboxPublisher publisher, @Value("${wonbank.outbox.batch-size:20}") int batchSize) {
		if (batchSize < 1 || batchSize > 100) {
			throw new IllegalStateException("outbox 실행당 처리 개수는 1~100이어야 합니다.");
		}

		this.publisher = publisher;
		this.batchSize = batchSize;
	}

	@Scheduled(scheduler = "outboxTaskScheduler", initialDelayString = "${wonbank.outbox.initial-delay-millis:1000}", fixedDelayString = "${wonbank.outbox.poll-interval-millis:1000}")
	public void relay() {
		for (int processed = 0; processed < batchSize; processed++) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			try {
				boolean claimed = publisher.publishNext();

				if (!claimed) {
					// 지금 처리할 이벤트가 없다.
					return;
				}
			} catch (RuntimeException exception) {
				// 선점 DB 오류 등은 다음 실행 주기에 다시 시도한다.
				log.warn("outbox 자동 실행을 중단하고 다음 주기에 재시도합니다.", exception);
				return;
			}
		}
	}
}