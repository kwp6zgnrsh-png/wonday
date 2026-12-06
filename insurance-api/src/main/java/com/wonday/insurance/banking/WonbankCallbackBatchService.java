package com.wonday.insurance.banking;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Service
@Slf4j
class WonbankCallbackBatchService {

	private final WonbankCallbackCandidateReader candidates;
	private final WonbankCallbackInboxProcessor processor;
	private final WonbankCallbackRetryStore retries;
	private final int batchSize;

	WonbankCallbackBatchService(WonbankCallbackCandidateReader candidates, WonbankCallbackInboxProcessor processor,
		WonbankCallbackRetryStore retries, @Value("${insurance.wonbank.callback-batch-size:20}") int batchSize) {
		if (batchSize < 1 || batchSize > 1000) {
			throw new IllegalArgumentException("콜백 배치 처리 개수는 1~1000이어야 합니다.");
		}

		this.candidates = candidates;
		this.processor = processor;
		this.retries = retries;
		this.batchSize = batchSize;
	}

	@Transactional(propagation = Propagation.NEVER)
	public void process() {
		if (Thread.currentThread().isInterrupted()) {
			return;
		}

		List<Long> selected = candidates.findCandidates(batchSize);

		for (Long inboxId : selected) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			try {
				processor.process(inboxId);
			} catch (RuntimeException exception) {
				if (Thread.currentThread().isInterrupted()) {
					return;
				}

				log.warn("원뱅킹 콜백 처리 실패: 수신함ID={}, 예외유형={}", inboxId, exception.getClass().getSimpleName());

				try {
					// 앞선 처리 트랜잭션이 롤백된 다음 별도 저장한다.
					retries.defer(inboxId);
				} catch (RuntimeException retryFailure) {
					log.warn("원뱅킹 콜백 재예약 실패: 수신함ID={}, 예외유형={}", inboxId, retryFailure.getClass().getSimpleName());
				}
			}
		}
	}
}