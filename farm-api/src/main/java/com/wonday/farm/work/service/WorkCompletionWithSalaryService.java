package com.wonday.farm.work.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.salary.payment.service.SalaryPaymentExecutionService;
import com.wonday.farm.work.dto.WorkCompletionResponse;

/* kwp6zgnrsh */
@Service
public class WorkCompletionWithSalaryService {

	private static final Logger log = LoggerFactory.getLogger(WorkCompletionWithSalaryService.class);

	private final WorkCompletionService completions;
	private final SalaryPaymentExecutionService payments;
	private final boolean enabled;

	public WorkCompletionWithSalaryService(WorkCompletionService completions, SalaryPaymentExecutionService payments,
		@Value("${farm.wonbank.enabled:false}") boolean enabled) {
		this.completions = completions;
		this.payments = payments;
		this.enabled = enabled;
	}

	@Transactional(propagation = Propagation.NEVER)
	public WorkCompletionResponse complete(long employerId, long assignmentId) {
		// 별도 빈의 트랜잭션이 정상 커밋된 뒤 반환된다.
		WorkCompletionResponse response = completions.complete(employerId, assignmentId);

		if (enabled) {
			try {
				payments.execute(assignmentId);
			} catch (RuntimeException exception) {
				// 완료된 근무는 유지하고, 지급은 저장된 상태에서 복구한다.
				log.warn("근무 완료 후 급여 처리 보류: assignmentId={}, errorType={}", assignmentId,
					exception.getClass().getSimpleName());
			}
		}

		return response;
	}
}