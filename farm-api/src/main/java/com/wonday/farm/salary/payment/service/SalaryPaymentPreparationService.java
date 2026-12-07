package com.wonday.farm.salary.payment.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.salary.payment.entity.SalaryPayment;
import com.wonday.farm.salary.payment.entity.SalaryPayment.Status;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException.Reason;
import com.wonday.farm.salary.payment.repository.SalaryPaymentRepository;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@Service
public class SalaryPaymentPreparationService {

	private final SalaryPaymentRepository payments;
	private final SalaryPaymentAccountReader accounts;
	private final EntityManager entityManager;
	private final Clock clock;
	private final long leaseSeconds;

	public SalaryPaymentPreparationService(SalaryPaymentRepository payments, SalaryPaymentAccountReader accounts,
		EntityManager entityManager, @Qualifier("farmWonbankClock") Clock clock,
		@Value("${farm.wonbank.salary-payment.lease-seconds:60}") long leaseSeconds) {
		if (leaseSeconds < 30 || leaseSeconds > 3600) {
			throw new IllegalArgumentException("급여 지급 선점 시간은 30~3600초여야 합니다.");
		}

		this.payments = payments;
		this.accounts = accounts;
		this.entityManager = entityManager;
		this.clock = clock;
		this.leaseSeconds = leaseSeconds;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public CurrentAccounts checkCurrentAccounts(SalaryPaymentPreparation preparation) {
		Objects.requireNonNull(preparation, "지급 준비 정보가 필요합니다.");

		WonbankSalaryPaymentRequest request = Objects.requireNonNull(preparation.request());

		Optional<SalaryPayment> found = payments.findByIdForUpdate(preparation.paymentId());

		if (found.isEmpty()) {
			return CurrentAccounts.STALE;
		}

		SalaryPayment payment = found.orElseThrow();
		entityManager.refresh(payment);

		if (!payment.ownsLease(preparation.paymentAttemptNumber(), preparation.leaseToken(), nowUtc())) {
			return CurrentAccounts.STALE;
		}

		if (request.attemptNumber() != preparation.paymentAttemptNumber()
			|| request.workAssignmentId() != payment.getWorkAssignmentId() || request.amount() != payment.getAmount()
			|| !Long.toString(payment.getEmployerId()).equals(request.employerExternalMemberId()) || !Long.toString(
			payment.getWorkerId()).equals(request.workerExternalMemberId()) || !Objects.equals(
			payment.getEmployerAccountRef(), preparation.employerAccountRef()) || !Objects.equals(
			payment.getWorkerAccountRef(), preparation.workerAccountRef()) || !Objects.equals(
			payment.getEmployerGrantRef(), request.employerGrantRef()) || !Objects.equals(payment.getWorkerGrantRef(),
			request.workerGrantRef())) {
			throw new IllegalStateException("기존 지급 요청과 준비 정보가 다릅니다.");
		}

		Optional<SalaryPaymentAccounts> available = accounts.findAvailable(payment.getEmployerId(), payment.getWorkerId());

		// 계좌 잠금을 기다리는 동안 선점이 만료됐는지도 확인한다.
		if (!payment.ownsLease(preparation.paymentAttemptNumber(), preparation.leaseToken(), nowUtc())) {
			return CurrentAccounts.STALE;
		}

		if (available.isEmpty()) {
			return CurrentAccounts.UNAVAILABLE;
		}

		SalaryPaymentAccounts selected = available.orElseThrow();
		boolean changed = !Objects.equals(selected.employerAccountRef(), payment.getEmployerAccountRef())
			|| !Objects.equals(selected.workerAccountRef(), payment.getWorkerAccountRef())
			|| !Objects.equals(selected.employerGrantRef(), payment.getEmployerGrantRef())
			|| !Objects.equals(selected.workerGrantRef(), payment.getWorkerGrantRef());

		return changed ? CurrentAccounts.CHANGED : CurrentAccounts.UNCHANGED;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public Optional<SalaryPaymentPreparation> prepare(long workAssignmentId) {
		if (workAssignmentId <= 0) {
			throw new IllegalArgumentException("근로배정 ID는 양수여야 합니다.");
		}

		SalaryPayment payment = payments.findByWorkAssignmentIdForUpdate(workAssignmentId)
			.orElseThrow(() -> new SalaryPaymentException(Reason.PAYMENT_NOT_FOUND));

		entityManager.refresh(payment);

		LocalDateTime nowUtc = nowUtc();

		if (!payment.isAvailableForProcessingAt(nowUtc)) {
			return Optional.empty();
		}

		boolean recovery = payment.getStatus() == Status.CONFIRMING;

		if (!recovery) {
			SalaryPaymentAccounts selected = accounts.read(payment.getEmployerId(), payment.getWorkerId());

			// 회원·연결·계좌 잠금을 기다린 시간을 반영한다.
			nowUtc = nowUtc();

			payment.beginRequest(selected.employerAccountRef(), selected.workerAccountRef(),
				selected.employerGrantRef(), selected.workerGrantRef(), UUID.randomUUID().toString(), nowUtc,
				nowUtc.plusSeconds(leaseSeconds));
		} else {
			// 결과 불명 요청은 현재 계좌 설정을 다시 읽지 않는다.
			payment.claimRecovery(UUID.randomUUID().toString(), nowUtc, nowUtc.plusSeconds(leaseSeconds));
		}

		WonbankSalaryPaymentRequest request = new WonbankSalaryPaymentRequest(payment.getWorkAssignmentId(),
			Long.toString(payment.getEmployerId()), Long.toString(payment.getWorkerId()), payment.getEmployerGrantRef(),
			payment.getWorkerGrantRef(), payment.getAmount(), payment.getPaymentAttemptNumber());

		payments.flush();

		return Optional.of(
			new SalaryPaymentPreparation(payment.getId(), payment.getPaymentAttemptNumber(), payment.getLeaseToken(),
				recovery, payment.getEmployerAccountRef(), payment.getWorkerAccountRef(), request));
	}

	public enum CurrentAccounts {
		UNCHANGED, CHANGED, UNAVAILABLE, STALE
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
	}
}