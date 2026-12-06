package com.wonday.insurance.premium;

import java.util.List;
import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Slf4j
@Service
class PremiumPaymentBatchService {

	private final PremiumPaymentCandidateReader candidates;
	private final PremiumPaymentCandidateProcessor processor;
	private final int batchSize;

	PremiumPaymentBatchService(PremiumPaymentCandidateReader candidates, PremiumPaymentCandidateProcessor processor,
		@Value("${insurance.premium.batch-size:20}") int batchSize) {
		if (batchSize < 1 || batchSize > 1000) {
			throw new IllegalArgumentException("보험료 배치 처리 개수는 1부터 1000까지여야 합니다.");
		}

		this.candidates = candidates;
		this.processor = processor;
		this.batchSize = batchSize;
	}

	@Transactional(propagation = Propagation.NEVER)
	public void processAutomaticPayments() {
		if (Thread.currentThread().isInterrupted()) {
			return;
		}

		List<PremiumPaymentCandidate> selected = candidates.findAutomaticPayments(batchSize);

		process("신규 자동출금", selected, processor::payAutomatically);
	}

	@Transactional(propagation = Propagation.NEVER)
	public void processConfirmations() {
		if (Thread.currentThread().isInterrupted()) {
			return;
		}

		List<PremiumPaymentCandidate> selected = candidates.findConfirmations(batchSize);

		process("기존 거래 확인", selected, processor::confirm);
	}

	private void process(String operation, List<PremiumPaymentCandidate> selected,
		Consumer<PremiumPaymentCandidate> action) {
		for (PremiumPaymentCandidate candidate : selected) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			try {
				action.accept(candidate);
			} catch (RuntimeException exception) {
				// 종료 요청이 전달됐다면 다음 후보를 실행하지 않는다.
				if (Thread.currentThread().isInterrupted()) {
					return;
				}

				// 예외 메시지나 요청 본문에는 민감한 정보가 포함될 수 있다.
				// 업무 식별값과 예외 유형만 기록한다.
				log.warn("보험료 후보 처리 실패: 작업={}, 계약ID={}, 회차={}, 예외유형={}", operation, candidate.contractId(),
					candidate.installmentNumber(), exception.getClass().getSimpleName());
			}
		}
	}
}