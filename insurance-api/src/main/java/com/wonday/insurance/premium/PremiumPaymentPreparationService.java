package com.wonday.insurance.premium;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankPremiumPaymentRequest;
import com.wonday.insurance.banklink.WonbankPremiumDebitAccount;
import com.wonday.insurance.banklink.WonbankPremiumDebitAccountReader;
import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.premium.PremiumBill.Status;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
class PremiumPaymentPreparationService {

	private final MemberAccessService members;
	private final PremiumBillingSourceReader sources;
	private final PremiumBillRepository bills;
	private final WonbankPremiumDebitAccountReader debitAccounts;
	private final EntityManager entityManager;
	private final Clock clock;
	private final long leaseSeconds;

	PremiumPaymentPreparationService(MemberAccessService members, PremiumBillingSourceReader sources,
		PremiumBillRepository bills, WonbankPremiumDebitAccountReader debitAccounts, EntityManager entityManager,
		Clock clock, @Value("${insurance.premium.payment-lease-seconds:60}") long leaseSeconds) {
		if (leaseSeconds < 1 || leaseSeconds > 3600) {
			throw new IllegalArgumentException("보험료 처리 선점 시간은 1~3600초여야 합니다.");
		}

		this.members = members;
		this.sources = sources;
		this.bills = bills;
		this.debitAccounts = debitAccounts;
		this.entityManager = entityManager;
		this.clock = clock;
		this.leaseSeconds = leaseSeconds;
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PremiumPaymentPlan prepare(long memberId, long contractId, int installmentNumber) {
		return prepareInternal(memberId, contractId, installmentNumber, false, null);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PremiumPaymentPlan prepare(long memberId, long contractId, int installmentNumber, long honeyAmount) {
		return prepareInternal(memberId, contractId, installmentNumber, false, honeyAmount);
	}

	private PremiumPaymentPlan prepareInternal(long memberId, long contractId, int installmentNumber,
		boolean automatic, @Nullable Long requestedHoneyAmount) {
		if (contractId <= 0 || installmentNumber < 1 || installmentNumber > 12) {
			throw new PremiumBillingException(HttpStatus.BAD_REQUEST, "INVALID_PREMIUM_PAYMENT_REQUEST",
				"보험 계약과 납부 회차를 확인해 주세요.");
		}

		members.lockWorker(memberId);
		members.requireWorker(memberId);

		lockOwnedContract(memberId, contractId);

		PremiumBill bill = bills.findForUpdateByContractIdAndInstallmentNumber(contractId, installmentNumber)
			.orElseThrow(
				() -> new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_BILL_REQUIRED", "보험료 청구를 먼저 생성해 주세요."));

		entityManager.refresh(bill, LockModeType.PESSIMISTIC_WRITE);

		long honeyAmount = requestedHoneyAmount == null ? bill.getHoneyAmount() : requestedHoneyAmount;
		try {
			bill.validateHoneySelection(honeyAmount);
		} catch (IllegalArgumentException exception) {
			throw new PremiumBillingException(HttpStatus.BAD_REQUEST, "INVALID_PREMIUM_HONEY_AMOUNT",
				"사용 꿀머니는 0 이상 보험료 이하여야 합니다.");
		} catch (IllegalStateException exception) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_SELECTION_CONFLICT",
				"이미 시작한 납부의 꿀머니 사용액은 변경할 수 없습니다.");
		}

		if (bill.getStatus() == Status.PAID) {
			return new PremiumPaymentPlan.AlreadyPaid(PremiumBillView.from(bill));
		}

		if (bill.getStatus() == Status.CONFIRMING) {
			return prepareRecovery(memberId, bill);
		}

		if (bill.getStatus() != Status.READY) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_NOT_ALLOWED", "납부할 수 없는 청구 상태입니다.");
		}

		PremiumBillingSource source = sources.read(memberId, contractId);

		if (!"ACTIVE".equals(source.status()) || !source.termsAccepted()) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_NOT_ALLOWED",
				"납부를 시작할 수 없는 계약입니다.");
		}

		if (nowUtc().isBefore(bill.getDueAt())) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_NOT_DUE", "납부 예정일 이후에 납부할 수 있습니다.");
		}

		WonbankPremiumDebitAccount account = debitAccounts.readForPayment(memberId);

		LocalDateTime now = nowUtc();

		if (automatic && !sources.isBeforeCoverageEnd(memberId, contractId, now)) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_AUTO_PAYMENT_NOT_ALLOWED",
				"보장 기간이 종료된 계약은 신규 자동출금을 시작할 수 없습니다.");
		}

		String token = UUID.randomUUID().toString();

		if (!automatic) {
			bill.clearStartRetryForManualPayment(now);
		}

		bill.startPayment(Long.toString(memberId), account.accountRef(), account.grantRef(), token,
			now.plusSeconds(leaseSeconds), now, honeyAmount);

		bills.flush();

		return execution(memberId, bill, token, false);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Optional<PremiumPaymentPlan> prepareAutomatic(PremiumPaymentCandidate candidate) {
		long memberId = candidate.memberId();
		long contractId = candidate.contractId();
		int installmentNumber = candidate.installmentNumber();

		members.lockWorker(memberId);
		members.requireWorker(memberId);

		lockOwnedContract(memberId, contractId);

		List<PremiumAutoPayment> settings = entityManager.createQuery("""
			select setting
			from PremiumAutoPayment setting
			where setting.contractId = :contractId
			""", PremiumAutoPayment.class).setParameter("contractId", contractId).getResultList();

		if (settings.isEmpty()) {
			return Optional.empty();
		}

		PremiumAutoPayment setting = settings.getFirst();

		// 설정 변경도 계약 잠금 후 수행된다.
		// 계약 잠금을 유지한 상태에서 최신 설정을 다시 읽는다.
		entityManager.refresh(setting);

		LocalDateTime enabledAt = setting.getEnabledAt();

		if (!setting.isEnabled() || enabledAt == null) {
			return Optional.empty();
		}

		Optional<PremiumBill> found = bills.findForUpdateByContractIdAndInstallmentNumber(contractId,
			installmentNumber);

		if (found.isEmpty()) {
			return Optional.empty();
		}

		PremiumBill bill = found.get();

		entityManager.refresh(bill, LockModeType.PESSIMISTIC_WRITE);

		LocalDateTime now = nowUtc();
		LocalDateTime nextAttemptAt = bill.getNextAttemptAt();

		if (bill.getStatus() != Status.READY || bill.getDueAt().isBefore(enabledAt) || now.isBefore(bill.getDueAt())
			|| (nextAttemptAt != null && now.isBefore(nextAttemptAt)) || !sources.isBeforeCoverageEnd(memberId,
			contractId, now)) {
			return Optional.empty();
		}

		return Optional.of(prepareInternal(memberId, contractId, installmentNumber, true, null));
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Optional<PremiumPaymentPlan> prepareConfirmation(PremiumPaymentCandidate candidate) {
		long memberId = candidate.memberId();

		// 이미 출금됐을 수 있는 요청의 확인에는 현재 WORKER 역할을 요구하지 않는다.
		List<Object> lockedMembers = entityManager.createQuery("""
				select member
				from Member member
				where member.id = :memberId
				""", Object.class)
			.setParameter("memberId", memberId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (lockedMembers.isEmpty()) {
			return Optional.empty();
		}

		lockOwnedContract(memberId, candidate.contractId());

		Optional<PremiumBill> found = bills.findForUpdateByContractIdAndInstallmentNumber(candidate.contractId(),
			candidate.installmentNumber());

		if (found.isEmpty()) {
			return Optional.empty();
		}

		PremiumBill bill = found.get();

		entityManager.refresh(bill, LockModeType.PESSIMISTIC_WRITE);

		if (bill.getStatus() != Status.CONFIRMING) {
			return Optional.empty();
		}

		// 자동출금 설정과 현재 계좌 설정을 확인하지 않는다.
		// 기존 요청 스냅샷과 선점·재시도 시각을 사용한다.
		PremiumPaymentPlan plan = prepareRecovery(memberId, bill);

		if (plan instanceof PremiumPaymentPlan.Waiting) {
			return Optional.empty();
		}

		return Optional.of(plan);
	}

	private PremiumPaymentPlan prepareRecovery(long memberId, PremiumBill bill) {
		LocalDateTime now = nowUtc();

		LocalDateTime leaseUntil = bill.getLeaseUntil();
		LocalDateTime nextAttemptAt = bill.getNextAttemptAt();

		if ((leaseUntil != null && now.isBefore(leaseUntil)) || (nextAttemptAt != null && now.isBefore(
			nextAttemptAt))) {
			return new PremiumPaymentPlan.Waiting(PremiumBillView.from(bill));
		}

		String token = UUID.randomUUID().toString();

		// 현재 계좌 설정을 읽지 않고 원래 요청 스냅샷을 사용한다.
		PremiumPaymentPlan.Execute execution = execution(memberId, bill, token, true);

		bill.claimForRecovery(token, now.plusSeconds(leaseSeconds), now);

		bills.flush();

		return execution;
	}

	private PremiumPaymentPlan.Execute execution(long memberId, PremiumBill bill, String token, boolean recovery) {
		if (!Long.toString(memberId).equals(bill.getExternalMemberId()) || bill.getSourceAccountRef() == null
			|| bill.getGrantRef() == null || bill.getRequestedAt() == null) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_SNAPSHOT_INVALID",
				"기존 수납 요청 정보를 확인할 수 없습니다.");
		}

		WonbankPremiumPaymentRequest request = new WonbankPremiumPaymentRequest(bill.getContractId(),
			bill.getInstallmentNumber(), bill.getExternalMemberId(), bill.getGrantRef(), bill.getAmount(),
			bill.getPaymentAttemptNumber(), bill.getHoneyAmount());

		return new PremiumPaymentPlan.Execute(memberId, bill.getId(), token, recovery, request,
			bill.getSourceAccountRef());
	}

	private void lockOwnedContract(long memberId, long contractId) {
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