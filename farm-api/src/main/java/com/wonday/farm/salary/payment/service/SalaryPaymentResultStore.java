package com.wonday.farm.salary.payment.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResolution;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.salary.payment.entity.SalaryPayment;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException.Reason;
import com.wonday.farm.salary.payment.repository.SalaryPaymentRepository;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@Service
public class SalaryPaymentResultStore {

	private final SalaryPaymentRepository payments;
	private final EntityManager entityManager;
	private final Clock clock;

	public SalaryPaymentResultStore(SalaryPaymentRepository payments, EntityManager entityManager,
		@Qualifier("farmWonbankClock") Clock clock) {
		this.payments = payments;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean complete(SalaryPaymentPreparation preparation, WonbankSalaryPaymentResult result) {
		Objects.requireNonNull(result, "급여 지급 완료 결과가 필요합니다.");

		SalaryPayment payment = lockAndValidate(preparation);

		boolean accepted = payment.completePayment(preparation.paymentAttemptNumber(), preparation.leaseToken(), result,
			nowUtc());

		if (accepted) {
			payments.flush();
		}

		return accepted;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean defer(SalaryPaymentPreparation preparation, String errorCode, long retryAfterSeconds) {
		if (retryAfterSeconds <= 0 || retryAfterSeconds > 86_400L) {
			throw new IllegalArgumentException("재확인 간격은 1~86400초여야 합니다.");
		}

		SalaryPayment payment = lockAndValidate(preparation);
		LocalDateTime now = nowUtc();

		boolean accepted = payment.deferConfirmation(preparation.paymentAttemptNumber(), preparation.leaseToken(),
			errorCode, now.plusSeconds(retryAfterSeconds), now);

		if (accepted) {
			payments.flush();
		}

		return accepted;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void completeFromCallback(long workAssignmentId, WonbankSalaryPaymentResult result) {
		Objects.requireNonNull(result, "급여 지급 완료 결과가 필요합니다.");

		if (workAssignmentId <= 0 || result.workAssignmentId() != workAssignmentId) {
			throw new IllegalArgumentException("콜백의 근로배정 ID가 일치하지 않습니다.");
		}

		SalaryPayment payment = payments.findByWorkAssignmentIdForUpdate(workAssignmentId)
			.orElseThrow(() -> new SalaryPaymentException(Reason.PAYMENT_NOT_FOUND));

		entityManager.refresh(payment);

		payment.completeFromCallback(result, nowUtc());

		payments.flush();
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean deferReady(long workAssignmentId, String errorCode, long retryAfterSeconds) {
		if (workAssignmentId <= 0 || retryAfterSeconds <= 0 || retryAfterSeconds > 86_400L) {
			throw new IllegalArgumentException("근로배정 ID와 재시도 간격을 확인해 주세요.");
		}

		java.util.Optional<SalaryPayment> found = payments.findByWorkAssignmentIdForUpdate(workAssignmentId);

		if (found.isEmpty()) {
			return false;
		}

		SalaryPayment payment = found.orElseThrow();
		entityManager.refresh(payment);

		LocalDateTime now = nowUtc();

		boolean accepted = payment.deferReady(errorCode, now.plusSeconds(retryAfterSeconds), now);

		if (accepted) {
			payments.flush();
		}

		return accepted;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean allowNextAttempt(SalaryPaymentPreparation preparation, WonbankSalaryPaymentResolution resolution) {
		Objects.requireNonNull(preparation, "급여 지급 준비 정보가 필요합니다.");
		Objects.requireNonNull(resolution, "지급 시도 정리 결과가 필요합니다.");

		if (resolution.status() != WonbankSalaryPaymentResolution.Status.RETRY_ALLOWED
			|| resolution.workAssignmentId() != preparation.request().workAssignmentId()
			|| resolution.attemptNumber() != preparation.paymentAttemptNumber()) {
			throw new IllegalArgumentException("지급 준비 정보와 시도 정리 결과가 일치하지 않습니다.");
		}

		long nextAttemptNumber = Objects.requireNonNull(resolution.nextAttemptNumber()).longValue();

		SalaryPayment payment = lockAndValidate(preparation);

		boolean accepted = payment.allowNextAttempt(preparation.paymentAttemptNumber(), preparation.leaseToken(),
			nextAttemptNumber, nowUtc());

		if (accepted) {
			payments.flush();
		}

		return accepted;
	}

	private SalaryPayment lockAndValidate(SalaryPaymentPreparation preparation) {
		Objects.requireNonNull(preparation, "급여 지급 준비 정보가 필요합니다.");

		if (preparation.paymentId() <= 0) {
			throw new IllegalArgumentException("급여 지급 ID를 확인해 주세요.");
		}

		WonbankSalaryPaymentRequest request = Objects.requireNonNull(preparation.request(), "급여 지급 요청이 필요합니다.");

		if (preparation.paymentAttemptNumber() != request.attemptNumber()) {
			throw new IllegalStateException("급여 지급 준비 정보와 요청의 시도 번호가 다릅니다.");
		}

		SalaryPayment payment = payments.findByIdForUpdate(preparation.paymentId())
			.orElseThrow(() -> new SalaryPaymentException(Reason.PAYMENT_NOT_FOUND));

		entityManager.refresh(payment);

		if (payment.getWorkAssignmentId() != request.workAssignmentId() || payment.getAmount() != request.amount()
			|| !"KRW".equals(payment.getCurrency()) || !Long.toString(payment.getEmployerId())
			.equals(request.employerExternalMemberId()) || !Long.toString(payment.getWorkerId())
			.equals(request.workerExternalMemberId())) {
			throw new IllegalStateException("급여 지급 준비 정보와 저장된 지급 건이 다릅니다.");
		}

		// 이후 시도로 넘어간 경우에는 기존 작업자의 계좌 정보를
		// 현재 요청 정보와 비교하지 않고, 선점 검사에서 반영을 거절한다.
		if (payment.getPaymentAttemptNumber() == preparation.paymentAttemptNumber()) {

			if (!Objects.equals(payment.getEmployerAccountRef(), preparation.employerAccountRef()) || !Objects.equals(
				payment.getWorkerAccountRef(), preparation.workerAccountRef()) || !Objects.equals(
				payment.getEmployerGrantRef(), request.employerGrantRef()) || !Objects.equals(
				payment.getWorkerGrantRef(), request.workerGrantRef())) {
				throw new IllegalStateException("급여 지급 준비 정보와 저장된 계좌·동의가 다릅니다.");
			}
		}

		return payment;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
	}
}