package com.wonday.insurance.assessment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Component
@Slf4j
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentOutboxRelay {

	private final WeatherAssessmentOutboxPublisher publisher;
	private final int batchSize;

	WeatherAssessmentOutboxRelay(WeatherAssessmentOutboxPublisher publisher,
		@Value("${insurance.assessment.outbox.batch-size:20}") int batchSize) {
		if (batchSize < 1 || batchSize > 100) {
			throw new IllegalStateException("실행당 발행 개수는 1~100이어야 합니다.");
		}

		this.publisher = publisher;
		this.batchSize = batchSize;
	}

	@Scheduled(scheduler = "weatherAssessmentOutboxScheduler", initialDelayString = "${insurance.assessment.outbox.initial-delay-millis:1000}", fixedDelayString = "${insurance.assessment.outbox.poll-interval-millis:1000}")
	public void relay() {
		for (int processed = 0; processed < batchSize; processed++) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			try {
				boolean claimed = publisher.publishNext();

				if (!claimed) {
					return;
				}
			} catch (RuntimeException exception) {
				// 선점 DB 오류 등은 이번 배치를 종료하고 다음 주기에 확인한다.
				log.warn("계산 요청 자동 발행을 다음 주기로 넘깁니다. type={}", exception.getClass().getSimpleName());

				return;
			}
		}
	}
}