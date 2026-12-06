package com.wonday.insurance.premium;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
class PremiumPaymentStartRetryStore {

	private final PremiumBillRepository bills;
	private final EntityManager entityManager;
	private final Clock clock;
	private final long retryAfterSeconds;

	PremiumPaymentStartRetryStore(PremiumBillRepository bills, EntityManager entityManager, Clock clock,
		@Value("${insurance.premium.start-retry-seconds:300}") long retryAfterSeconds) {
		if (retryAfterSeconds < 1 || retryAfterSeconds > 3600) {
			throw new IllegalArgumentException("보험료 신규 출금 재시도 간격은 1~3600초여야 합니다.");
		}

		this.bills = bills;
		this.entityManager = entityManager;
		this.clock = clock;
		this.retryAfterSeconds = retryAfterSeconds;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean schedule(PremiumPaymentCandidate candidate, String errorCode) {
		validate(candidate, errorCode);

		// 다른 보험료 처리와 동일하게 회원 → 계약 → 청구 순서로 잠근다.
		List<Object> members = entityManager.createQuery("""
				select member
				from Member member
				where member.id = :memberId
				""", Object.class)
			.setParameter("memberId", candidate.memberId())
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (members.isEmpty()) {
			return false;
		}

		List<Object> contracts = entityManager.createQuery("""
				select contract
				from InsuranceContract contract
				where contract.id = :contractId
				  and contract.memberId = :memberId
				""", Object.class)
			.setParameter("contractId", candidate.contractId())
			.setParameter("memberId", candidate.memberId())
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (contracts.isEmpty()) {
			return false;
		}

		// 설정 해제 후에는 신규 자동출금의 재시도도 예약하지 않는다.
		List<Boolean> settings = entityManager.createQuery("""
			select setting.enabled
			from PremiumAutoPayment setting
			where setting.contractId = :contractId
			""", Boolean.class).setParameter("contractId", candidate.contractId()).getResultList();

		if (settings.isEmpty() || !Boolean.TRUE.equals(settings.getFirst())) {
			return false;
		}

		Optional<PremiumBill> found = bills.findForUpdateByContractIdAndInstallmentNumber(candidate.contractId(),
			candidate.installmentNumber());

		if (found.isEmpty()) {
			return false;
		}

		PremiumBill bill = found.get();

		entityManager.refresh(bill, LockModeType.PESSIMISTIC_WRITE);

		// 실패 이후 다른 작업자가 출금을 시작하거나 완료했을 수 있다.
		if (bill.getStatus() != PremiumBill.Status.READY) {
			return false;
		}

		LocalDateTime now = nowUtc();

		if (now.isBefore(bill.getDueAt())) {
			return false;
		}

		LocalDateTime nextAttemptAt = bill.getNextAttemptAt();

		// 다른 작업자가 이미 예약했다면 시각을 다시 뒤로 밀지 않는다.
		if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
			return false;
		}

		bill.deferPaymentStart(errorCode, now.plusSeconds(retryAfterSeconds), now);

		bills.flush();

		return true;
	}

	private void validate(PremiumPaymentCandidate candidate, String errorCode) {
		if (candidate == null || candidate.memberId() <= 0 || candidate.contractId() <= 0
			|| candidate.installmentNumber() < 1 || candidate.installmentNumber() > 12) {
			throw new IllegalArgumentException("올바른 보험료 처리 후보가 필요합니다.");
		}

		if (errorCode == null || !errorCode.matches("[A-Z0-9_]{1,64}")) {
			throw new IllegalArgumentException("올바른 신규 출금 재시도 사유 코드가 필요합니다.");
		}
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}