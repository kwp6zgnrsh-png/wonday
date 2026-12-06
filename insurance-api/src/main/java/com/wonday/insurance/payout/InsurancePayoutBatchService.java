package com.wonday.insurance.payout;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Service
@Slf4j
class InsurancePayoutBatchService {

	private final InsurancePayoutCandidateReader candidates;
	private final InsurancePayoutExecutionService executions;
	private final InsurancePayoutStartRetryStore retries;
	private final int batchSize;

	InsurancePayoutBatchService(InsurancePayoutCandidateReader candidates, InsurancePayoutExecutionService executions,
		InsurancePayoutStartRetryStore retries, @Value("${insurance.payout.batch-size:20}") int batchSize) {
		if (batchSize < 1 || batchSize > 1000) {
			throw new IllegalArgumentException("지급 배치 처리 개수는 1~1000이어야 합니다.");
		}

		this.candidates = candidates;
		this.executions = executions;
		this.retries = retries;
		this.batchSize = batchSize;
	}

	@Transactional(propagation = Propagation.NEVER)
	public void process() {
		if (Thread.currentThread().isInterrupted()) {
			return;
		}

		List<Long> selected = candidates.findCandidates(batchSize);

		for (Long claimCaseId : selected) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			try {
				executions.executeApproved(claimCaseId);
			} catch (RuntimeException exception) {
				if (Thread.currentThread().isInterrupted()) {
					return;
				}

				log.warn("승인된 보험금 지급 처리 실패: 청구ID={}, 예외유형={}", claimCaseId, exception.getClass().getSimpleName());

				try {
					retries.defer(claimCaseId);
				} catch (RuntimeException retryFailure) {
					log.warn("보험금 신규 지급 재예약 실패: 청구ID={}, 예외유형={}", claimCaseId,
						retryFailure.getClass().getSimpleName());
				}
			}
		}
	}
}