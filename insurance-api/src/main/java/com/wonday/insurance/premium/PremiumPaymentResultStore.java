package com.wonday.insurance.premium;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankPremiumPaymentRequest;
import com.wonday.insurance.banking.WonbankPremiumPaymentResolutionResponse;
import com.wonday.insurance.banking.WonbankPremiumPaymentResponse;
import com.wonday.insurance.banking.WonbankPremiumTransactionResponse;
import com.wonday.insurance.banklink.WonbankPremiumDebitAccount;
import com.wonday.insurance.banklink.WonbankPremiumDebitAccountReader;
import com.wonday.insurance.premium.PremiumBill.Status;
import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class PremiumPaymentResultStore {

	private final PremiumBillRepository bills;
	private final EntityManager entityManager;
	private final Clock clock;
	private final WonbankPremiumDebitAccountReader debitAccounts;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public PremiumBillView complete(Execute plan, WonbankPremiumPaymentResponse response) {
		Objects.requireNonNull(response, "수납 응답이 필요합니다.");

		validatePaymentResponse(plan, response);

		PremiumPaymentReceipt receipt = new PremiumPaymentReceipt(response.contractId(), response.installmentNumber(),
			response.transactionRef(), response.sourceAccountRef(), response.insurerAccountRef(), response.amount(),
			response.currency(), toUtc(response.completedAt()), response.honeyAmount());

		return completeInternal(plan, receipt);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public PremiumBillView completeFromQuery(Execute plan, WonbankPremiumTransactionResponse response) {
		Objects.requireNonNull(plan, "수납 준비 정보가 필요합니다.");
		Objects.requireNonNull(response, "거래 조회 결과가 필요합니다.");

		WonbankPremiumPaymentRequest request = plan.request();

		String businessReference = "premium:" + request.contractId() + ":" + request.installmentNumber();

		if (response.status() != WonbankPremiumTransactionResponse.Status.SUCCEEDED || !businessReference.equals(
			response.businessReference()) || response.amount() != request.amount() || response.honeyAmount() != request.honeyAmount() || !plan.sourceAccountRef()
			.equals(response.sourceAccountRef()) || response.completedAt() == null) {
			throw invalidResponse();
		}

		PremiumPaymentReceipt receipt = new PremiumPaymentReceipt(request.contractId(), request.installmentNumber(),
			response.transactionRef(), response.sourceAccountRef(), response.destinationAccountRef(), response.amount(),
			response.currency(), toUtc(response.completedAt()), response.honeyAmount());

		return completeInternal(plan, receipt);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public PremiumBillView defer(Execute plan, String errorCode, long retryAfterSeconds) {
		if (retryAfterSeconds < 1 || retryAfterSeconds > 3600) {
			throw new IllegalArgumentException("재확인 간격은 1~3600초여야 합니다.");
		}

		PremiumBill bill = lockBill(plan);
		LocalDateTime now = nowUtc();

		// 다른 작업자가 이미 완료했거나 선점을 인계받았다면 변경하지 않는다.
		if (!ownsCurrentLease(bill, plan, now)) {
			return PremiumBillView.from(bill);
		}

		bill.deferConfirmation(plan.leaseToken(), errorCode, now.plusSeconds(retryAfterSeconds), now);

		bills.flush();

		return PremiumBillView.from(bill);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void completeFromCallback(WonbankPremiumPaymentResponse response) {
		Objects.requireNonNull(response, "수납 성공 결과가 필요합니다.");

		List<Long> owners = entityManager.createQuery("""
			select contract.memberId
			from InsuranceContract contract
			where contract.id = :contractId
			""", Long.class).setParameter("contractId", response.contractId()).getResultList();

		if (owners.size() != 1) {
			throw contextChanged();
		}

		long memberId = owners.getFirst();

		// 기존 수납 준비·결과 저장과 동일한 잠금 순서를 유지한다.
		List<Object> members = entityManager.createQuery("""
				select member
				from Member member
				where member.id = :memberId
				""", Object.class)
			.setParameter("memberId", memberId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (members.isEmpty()) {
			throw contextChanged();
		}

		List<Object> contracts = entityManager.createQuery("""
				select contract
				from InsuranceContract contract
				where contract.id = :contractId
				  and contract.memberId = :memberId
				""", Object.class)
			.setParameter("contractId", response.contractId())
			.setParameter("memberId", memberId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (contracts.isEmpty()) {
			throw contextChanged();
		}

		PremiumBill bill = bills.findForUpdateByContractIdAndInstallmentNumber(response.contractId(),
			Math.toIntExact(response.installmentNumber())).orElseThrow(this::contextChanged);

		entityManager.refresh(bill, LockModeType.PESSIMISTIC_WRITE);

		if (!Long.toString(memberId).equals(bill.getExternalMemberId())) {
			throw contextChanged();
		}

		PremiumPaymentReceipt receipt = new PremiumPaymentReceipt(response.contractId(), response.installmentNumber(),
			response.transactionRef(), response.sourceAccountRef(), response.insurerAccountRef(), response.amount(),
			response.currency(), toUtc(response.completedAt()), response.honeyAmount());

		// 기존 청구의 금액·출금 계좌·성공 결과를 엔티티에서 대조한다.
		bill.completeFromCallback(receipt, nowUtc());

		bills.flush();
	}

	private PremiumBillView completeInternal(Execute plan, PremiumPaymentReceipt receipt) {
		PremiumBill bill = lockBill(plan);
		LocalDateTime now = nowUtc();

		// PAID는 동일 결과인지 Entity에서 확인한다.
		// 미완료 상태에서 선점을 잃었다면 기존 작업자는 결과를 반영하지 않는다.
		if (bill.getStatus() != Status.PAID && !ownsCurrentLease(bill, plan, now)) {
			return PremiumBillView.from(bill);
		}

		try {
			bill.completePayment(plan.leaseToken(), receipt, now);
		} catch (IllegalStateException exception) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_RESULT_CONFLICT",
				"이미 저장된 보험료 납부 결과와 다른 결과가 확인되었습니다.");
		}

		bills.flush();

		return PremiumBillView.from(bill);
	}

	private PremiumBill lockBill(Execute plan) {
		Objects.requireNonNull(plan, "수납 준비 정보가 필요합니다.");

		WonbankPremiumPaymentRequest request = Objects.requireNonNull(plan.request(), "원래 수납 요청이 필요합니다.");

		if (!Long.toString(plan.memberId()).equals(request.externalMemberId())) {
			throw contextChanged();
		}

		// 수납 준비와 동일한 회원 → 계약 → 청구 잠금 순서.
		// 이미 이동한 돈의 결과 저장에는 현재 WORKER 역할을 요구하지 않는다.
		List<Object> members = entityManager.createQuery("""
				select member
				from Member member
				where member.id = :memberId
				""", Object.class)
			.setParameter("memberId", plan.memberId())
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (members.isEmpty()) {
			throw contextChanged();
		}

		List<Object> contracts = entityManager.createQuery("""
				select contract
				from InsuranceContract contract
				where contract.id = :contractId
				  and contract.memberId = :memberId
				""", Object.class)
			.setParameter("contractId", request.contractId())
			.setParameter("memberId", plan.memberId())
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (contracts.isEmpty()) {
			throw contextChanged();
		}

		PremiumBill bill = bills.findForUpdateByContractIdAndInstallmentNumber(request.contractId(),
			Math.toIntExact(request.installmentNumber())).orElseThrow(this::contextChanged);

		entityManager.refresh(bill, LockModeType.PESSIMISTIC_WRITE);

		if (!Objects.equals(bill.getId(), plan.billId()) || bill.getPaymentAttemptNumber() != request.attemptNumber()
			|| bill.getHoneyAmount() != request.honeyAmount() || bill.getAmount() != request.amount()
			|| !request.externalMemberId().equals(bill.getExternalMemberId())
			|| !request.grantRef().equals(bill.getGrantRef()) || !plan.sourceAccountRef()
			.equals(bill.getSourceAccountRef())) {
			throw contextChanged();
		}

		return bill;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public PremiumBillView reopenAfterResolution(Execute plan, WonbankPremiumPaymentResolutionResponse response,
		long retryAfterSeconds) {
		Objects.requireNonNull(plan, "기존 수납 준비 정보가 필요합니다.");
		Objects.requireNonNull(response, "출금 시도 정리 결과가 필요합니다.");

		if (retryAfterSeconds < 1 || retryAfterSeconds > 3600) {
			throw new IllegalArgumentException("재확인 간격은 1~3600초여야 합니다.");
		}

		WonbankPremiumPaymentRequest request = plan.request();
		Long nextAttemptNumber = response.nextAttemptNumber();

		if (response.status() != WonbankPremiumPaymentResolutionResponse.Status.RETRY_ALLOWED
			|| response.contractId() != request.contractId()
			|| response.installmentNumber() != request.installmentNumber()
			|| response.attemptNumber() != request.attemptNumber() || response.payment() != null
			|| request.attemptNumber() == Long.MAX_VALUE || nextAttemptNumber == null
			|| nextAttemptNumber != request.attemptNumber() + 1L) {
			throw invalidResponse();
		}

		PremiumBill bill = lockBill(plan);

		if (!ownsCurrentLease(bill, plan, nowUtc())) {
			return PremiumBillView.from(bill);
		}

		Optional<WonbankPremiumDebitAccount> replacement = debitAccounts.findReplacementForPayment(plan.memberId(),
			request.grantRef());

		LocalDateTime now = nowUtc();

		if (!ownsCurrentLease(bill, plan, now)) {
			return PremiumBillView.from(bill);
		}

		if (replacement.isEmpty()) {
			// 원뱅킹에서 이전 시도는 차단했더라도
			// 새 동의가 없으면 기존 요청 정보를 유지한다.
			bill.deferConfirmation(plan.leaseToken(), "WONBANK_NEW_GRANT_REQUIRED", now.plusSeconds(retryAfterSeconds),
				now);
		} else {
			bill.reopenWithNextAttempt(plan.leaseToken(), request.attemptNumber(), nextAttemptNumber,
				request.grantRef(), replacement.orElseThrow().grantRef(), now);
		}

		bills.flush();

		return PremiumBillView.from(bill);
	}

	private boolean ownsCurrentLease(PremiumBill bill, Execute plan, LocalDateTime now) {
		LocalDateTime until = bill.getLeaseUntil();

		return bill.getStatus() == Status.CONFIRMING && plan.leaseToken().equals(bill.getLeaseToken()) && until != null
			&& now.isBefore(until);
	}

	private void validatePaymentResponse(Execute plan, WonbankPremiumPaymentResponse response) {
		Objects.requireNonNull(plan, "수납 준비 정보가 필요합니다.");

		WonbankPremiumPaymentRequest request = plan.request();

		if (response.contractId() != request.contractId() || response.installmentNumber() != request.installmentNumber()
			|| response.amount() != request.amount() || response.honeyAmount() != request.honeyAmount() || !plan.sourceAccountRef().equals(response.sourceAccountRef())) {
			throw invalidResponse();
		}
	}

	private LocalDateTime toUtc(java.time.OffsetDateTime value) {
		return value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private PremiumBillingException contextChanged() {
		return new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_CONTEXT_CHANGED",
			"보험료 수납 요청과 저장된 청구 정보가 일치하지 않습니다.");
	}

	private PremiumBillingException invalidResponse() {
		return new PremiumBillingException(HttpStatus.BAD_GATEWAY, "INVALID_PREMIUM_PAYMENT_RESPONSE",
			"원뱅킹 수납 결과가 원래 요청과 일치하지 않습니다.");
	}
}