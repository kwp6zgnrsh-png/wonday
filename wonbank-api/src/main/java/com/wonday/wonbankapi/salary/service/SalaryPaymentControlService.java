package com.wonday.wonbankapi.salary.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.entity.SalaryPaymentControl;
import com.wonday.wonbankapi.salary.exception.SalaryPaymentAttemptBlockedException;
import com.wonday.wonbankapi.salary.repository.SalaryPaymentControlRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
public class SalaryPaymentControlService {

	private final SalaryPaymentControlRepository controls;
	private final EntityManager entityManager;
	private final Clock clock;

	public SalaryPaymentControlService(SalaryPaymentControlRepository controls, EntityManager entityManager,
		Clock clock) {
		this.controls = controls;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void bindForPayment(SalaryPaymentRequest request) {
		SalaryPaymentControl control = lock(request);

		if (request.attemptNumber() < control.getAttemptNumber()) {
			throw new SalaryPaymentAttemptBlockedException();
		}

		try {
			control.bindAttempt(request.attemptNumber(), request.employerExternalMemberId(),
				request.workerExternalMemberId(), request.amount(), request.employerGrantRef(),
				request.workerGrantRef(), nowUtc());
		} catch (IllegalArgumentException | IllegalStateException exception) {
			throw conflict();
		}

		controls.flush();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public SalaryPaymentControl lock(SalaryPaymentRequest request) {
		Objects.requireNonNull(request, "급여 지급 요청이 필요합니다.");

		Optional<SalaryPaymentControl> existing = controls.findByWorkAssignmentIdForUpdate(request.workAssignmentId());

		SalaryPaymentControl control;

		if (existing.isPresent()) {
			control = existing.orElseThrow();

			entityManager.refresh(control, LockModeType.PESSIMISTIC_WRITE);
		} else {
			control = SalaryPaymentControl.create(request.workAssignmentId(), request.employerExternalMemberId(),
				request.workerExternalMemberId(), request.amount(), nowUtc());

			// 동시 최초 생성 충돌은 현재 트랜잭션 전체를 롤백한다.
			control = controls.saveAndFlush(control);
		}

		if (!control.getEmployerExternalMemberId().equals(request.employerExternalMemberId())
			|| !control.getWorkerExternalMemberId().equals(request.workerExternalMemberId())
			|| control.getAmount() != request.amount()) {
			throw conflict();
		}

		return control;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
	}

	private ResponseStatusException conflict() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "급여 지급 시도 또는 기존 요청 정보가 일치하지 않습니다.");
	}
}