package com.wonday.farm.salary.payment.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/* kwp6zgnrsh */
@Component
@ConditionalOnProperty(name = {"farm.wonbank.enabled",
	"farm.wonbank.salary-payment.background-enabled"}, havingValue = "true")
public class SalaryPaymentBackgroundService {

	private static final Logger log = LoggerFactory.getLogger(SalaryPaymentBackgroundService.class);

	private final SalaryPaymentCandidateReader candidates;
	private final SalaryPaymentExecutionService executions;
	private final int batchSize;

	public SalaryPaymentBackgroundService(SalaryPaymentCandidateReader candidates,
		SalaryPaymentExecutionService executions,
		@Value("${farm.wonbank.salary-payment.batch-size:20}") int batchSize) {
		if (batchSize <= 0 || batchSize > 100) {
			throw new IllegalArgumentException("급여 배치 크기는 1~100이어야 합니다.");
		}

		this.candidates = candidates;
		this.executions = executions;
		this.batchSize = batchSize;
	}

	@Scheduled(scheduler = "salaryPaymentScheduler", fixedDelayString = "${farm.wonbank.salary-payment.fixed-delay-ms:10000}")
	public void runOnce() {
		List<Long> assignmentIds = candidates.findCandidates(batchSize);

		for (Long assignmentId : assignmentIds) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}

			try {
				executions.execute(assignmentId.longValue());
			} catch (RuntimeException exception) {
				log.warn("급여 복구 처리 실패: assignmentId={}, errorType={}", assignmentId,
					exception.getClass().getSimpleName());
			}
		}
	}
}