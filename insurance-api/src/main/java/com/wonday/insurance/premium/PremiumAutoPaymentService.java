package com.wonday.insurance.premium;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banklink.WonbankPremiumDebitAccountReader;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class PremiumAutoPaymentService {

	private final MemberAccessService members;
	private final PremiumBillingSourceReader sources;
	private final PremiumBillRepository bills;
	private final PremiumAutoPaymentRepository settings;
	private final WonbankPremiumDebitAccountReader debitAccounts;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public PremiumAutoPaymentView find(long memberId, long contractId) {
		sources.read(memberId, contractId);

		return settings.findByContractId(contractId)
			.map(PremiumAutoPaymentView::from)
			.orElseGet(() -> PremiumAutoPaymentView.notConfigured(contractId));
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PremiumAutoPaymentView enable(long memberId, long contractId) {
		lockOwnedContract(memberId, contractId);

		PremiumBillingSource source = sources.read(memberId, contractId);

		if (!"ACTIVE".equals(source.status()) || !source.termsAccepted()) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_AUTO_PAYMENT_NOT_ALLOWED",
				"자동 납부를 신청할 수 없는 계약입니다.");
		}

		List<PremiumBill> schedule = bills.findByContractIdOrderByInstallmentNumberAsc(contractId);

		if (schedule.size() != 12) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_BILL_SCHEDULE_REQUIRED",
				"보험료 12회 청구 일정을 먼저 준비해 주세요.");
		}

		// 보험 DB의 현재 출금 설정과 만료 여부를 확인한다.
		// 원뱅킹 HTTP 호출은 하지 않는다.
		debitAccounts.readForPayment(memberId);

		Optional<PremiumAutoPayment> existing = lockSetting(contractId);

		LocalDateTime now = nowUtc();

		if (!sources.isBeforeCoverageEnd(memberId, contractId, now)) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_AUTO_PAYMENT_NOT_ALLOWED",
				"보장 기간이 종료된 계약은 자동출금을 신청할 수 없습니다.");
		}

		PremiumAutoPayment setting = existing.orElseGet(() -> PremiumAutoPayment.create(contractId, now));

		setting.enable(now);

		PremiumAutoPayment saved = settings.saveAndFlush(setting);

		return PremiumAutoPaymentView.from(saved);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PremiumAutoPaymentView disable(long memberId, long contractId) {
		lockOwnedContract(memberId, contractId);

		Optional<PremiumAutoPayment> existing = lockSetting(contractId);

		if (existing.isEmpty()) {
			return PremiumAutoPaymentView.notConfigured(contractId);
		}

		PremiumAutoPayment setting = existing.get();

		// 계좌가 해제·만료됐거나 계약이 종료돼도 자동 납부는 끌 수 있다.
		setting.disable(nowUtc());

		settings.flush();

		return PremiumAutoPaymentView.from(setting);
	}

	private Optional<PremiumAutoPayment> lockSetting(long contractId) {
		Optional<PremiumAutoPayment> existing = settings.findForUpdateByContractId(contractId);

		if (existing.isPresent()) {
			entityManager.refresh(existing.get(), LockModeType.PESSIMISTIC_WRITE);
		}

		return existing;
	}

	private void lockOwnedContract(long memberId, long contractId) {
		if (contractId <= 0) {
			throw new PremiumBillingException(HttpStatus.BAD_REQUEST, "INVALID_CONTRACT_ID", "보험 계약 ID를 확인해 주세요.");
		}

		// 최초 설정은 행이 없으므로 회원·계약부터 잠근다.
		members.lockWorker(memberId);
		members.requireWorker(memberId);

		List<Object> owned = entityManager.createQuery("""
				select contract
				from InsuranceContract contract
				where contract.id = :contractId
				  and contract.memberId = :memberId
				""", Object.class)
			.setParameter("contractId", contractId)
			.setParameter("memberId", memberId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (owned.isEmpty()) {
			throw new PremiumBillingException(HttpStatus.NOT_FOUND, "CONTRACT_NOT_FOUND", "본인의 보험 계약을 찾을 수 없습니다.");
		}
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}