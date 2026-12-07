package com.wonday.farm.salary.payment.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.salary.payment.entity.SalaryPayment;
import com.wonday.farm.salary.payment.repository.SalaryPaymentRepository;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.exception.WorkCompletionException;
import com.wonday.farm.work.repository.WorkAssignmentRepository;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@Service
public class SalaryPaymentCreationService {

	private final WorkAssignmentRepository assignments;
	private final SalaryPaymentRepository payments;
	private final EntityManager entityManager;
	private final Clock clock;

	public SalaryPaymentCreationService(WorkAssignmentRepository assignments, SalaryPaymentRepository payments,
		EntityManager entityManager, @Qualifier("farmWonbankClock") Clock clock) {
		this.assignments = assignments;
		this.payments = payments;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public SalaryPayment createForCompletedAssignment(long assignmentId) {
		if (assignmentId <= 0) {
			throw WorkCompletionException.invalidRequest();
		}

		WorkAssignment assignment = assignments.findByIdForUpdate(assignmentId)
			.orElseThrow(WorkCompletionException::notFound);

		// 호출한 근무 완료 트랜잭션의 변경 사항을 유지한다.
		// 여기서 assignment를 refresh하면 방금 기록한 완료 정보가 사라질 수 있다.
		WorkAssignmentRepository.Ownership ownership = assignments.findOwnership(assignmentId)
			.orElseThrow(WorkCompletionException::notFound);

		LocalDateTime completedAtUtc = assignment.getCompletedAtUtc();
		Long completedBy = assignment.getCompletedBy();

		if (completedAtUtc == null || completedBy == null || completedBy.longValue() != ownership.getEmployerId()
			|| ownership.getEmployerId() <= 0 || ownership.getWorkerId() <= 0
			|| ownership.getEmployerId() == ownership.getWorkerId() || assignment.getAgreedDailyWage() <= 0) {
			throw WorkCompletionException.unavailable();
		}

		Optional<SalaryPayment> existing = payments.findByWorkAssignmentIdForUpdate(assignmentId);

		if (existing.isPresent()) {
			SalaryPayment payment = existing.get();
			entityManager.refresh(payment);

			if (!payment.matchesSource(assignmentId, ownership.getEmployerId(), ownership.getWorkerId(),
				assignment.getAgreedDailyWage(), completedAtUtc)) {
				throw WorkCompletionException.unavailable();
			}

			return payment;
		}

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);

		if (nowUtc.isBefore(completedAtUtc)) {
			throw WorkCompletionException.unavailable();
		}

		SalaryPayment payment = SalaryPayment.ready(assignmentId, ownership.getEmployerId(), ownership.getWorkerId(),
			assignment.getAgreedDailyWage(), completedAtUtc, nowUtc);

		return payments.saveAndFlush(payment);
	}
}