package com.wonday.farm.banking.callback.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/* kwp6zgnrsh */
@Service
public class WonbankCallbackBatchService {

	private static final Logger log = LoggerFactory.getLogger(WonbankCallbackBatchService.class);

	private final WonbankCallbackCandidateReader candidates;
	private final WonbankCallbackInboxProcessor processor;
	private final WonbankCallbackRetryStore retries;
	private final int batchSize;

	public WonbankCallbackBatchService(WonbankCallbackCandidateReader candidates,
		WonbankCallbackInboxProcessor processor, WonbankCallbackRetryStore retries,
		@Value("${farm.wonbank.callback.batch-size:20}") int batchSize) {
		if (batchSize <= 0 || batchSize > 100) {
			throw new IllegalArgumentException("콜백 배치 크기는 1~100이어야 합니다.");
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
				processor.process(inboxId.longValue());
			} catch (RuntimeException exception) {
				if (Thread.currentThread().isInterrupted()) {
					return;
				}

				log.warn("원뱅킹 콜백 처리 실패: inboxId={}, errorType={}", inboxId, exception.getClass().getSimpleName());

				try {
					// 처리 트랜잭션이 롤백된 뒤 별도 트랜잭션으로 저장한다.
					retries.defer(inboxId.longValue());
				} catch (RuntimeException retryFailure) {
					log.warn("원뱅킹 콜백 재예약 실패: inboxId={}, errorType={}", inboxId,
						retryFailure.getClass().getSimpleName());
				}
			}
		}
	}
}