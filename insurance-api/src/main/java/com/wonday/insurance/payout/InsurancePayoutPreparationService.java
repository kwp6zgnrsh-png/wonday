package com.wonday.insurance.payout;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankClaimPayoutRequest;
import com.wonday.insurance.banklink.WonbankPayoutReceiveAccount;
import com.wonday.insurance.banklink.WonbankPayoutReceiveAccountReader;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class InsurancePayoutPreparationService {

	private static final long LEASE_SECONDS = 60L;

	private final InsurancePayoutRepository payouts;
	private final WonbankPayoutReceiveAccountReader receiveAccounts;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public InsurancePayoutPlan prepare(long claimCaseId) {
		if (claimCaseId <= 0) {
			throw new IllegalArgumentException("유효한 청구 ID가 필요합니다.");
		}

		long memberId = findMemberId(claimCaseId);

		// 계좌 설정 변경과 동일하게 회원을 먼저 잠근다.
		lockMember(memberId);

		// 승인·청구 상태 변경과 지급 준비를 직렬화한다.
		lockClaim(claimCaseId);

		// 잠금 획득 후 값 조회로 현재 승인 근거를 다시 읽는다.
		InsurancePayoutSource source = readSource(claimCaseId);

		if (source.memberId() != memberId) {
			throw conflict("청구 소유 회원이 변경되었습니다. 지급 정보를 다시 확인해 주세요.");
		}

		InsurancePayout payout = payouts.findForUpdateByClaimCaseId(claimCaseId)
			.orElseThrow(() -> conflict("승인된 보험금 지급 대기 건이 없습니다."));

		// 요청 범위 영속성 컨텍스트에 남아 있는 이전 값을 사용하지 않는다.
		entityManager.refresh(payout, LockModeType.PESSIMISTIC_WRITE);

		validateApproval(payout, source);

		long payoutId = Objects.requireNonNull(payout.getId(), "지급 ID가 필요합니다.");

		if (payout.getStatus() == InsurancePayout.Status.PAID) {
			return new InsurancePayoutPlan.AlreadyPaid(payoutId);
		}

		if (!"APPROVED".equals(source.claimStatus())) {
			throw conflict("최종 승인된 청구만 지급을 진행할 수 있습니다.");
		}

		LocalDateTime now = nowUtc();

		if (payout.getStatus() == InsurancePayout.Status.CONFIRMING) {
			return prepareRecovery(payout, now);
		}

		if (payout.getStatus() != InsurancePayout.Status.READY) {
			throw conflict("지급을 시작할 수 없는 상태입니다.");
		}

		if (payout.getNextAttemptAt() != null && now.isBefore(payout.getNextAttemptAt())) {

			return new InsurancePayoutPlan.Waiting(payoutId);
		}

		// 신규 지급일 때만 현재 수령 계좌 설정을 읽는다.
		WonbankPayoutReceiveAccount account = receiveAccounts.readForPayment(memberId);

		// 수령 계좌 잠금을 기다린 시간을 선점 유효기간에서 제외한다.
		LocalDateTime startedAt = nowUtc();
		String leaseToken = UUID.randomUUID().toString();

		payout.startPayment(Long.toString(memberId), account.accountRef(), account.grantRef(), leaseToken,
			startedAt.plusSeconds(LEASE_SECONDS), startedAt);

		payouts.flush();

		return execution(payout, leaseToken, false);
	}

	private InsurancePayoutPlan prepareRecovery(InsurancePayout payout, LocalDateTime now) {
		long payoutId = Objects.requireNonNull(payout.getId());

		LocalDateTime leaseUntil = payout.getLeaseUntil();

		if (leaseUntil != null && now.isBefore(leaseUntil)) {
			return new InsurancePayoutPlan.Waiting(payoutId);
		}

		LocalDateTime nextAttemptAt = payout.getNextAttemptAt();

		if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
			return new InsurancePayoutPlan.Waiting(payoutId);
		}

		String leaseToken = UUID.randomUUID().toString();

		payout.claimForRecovery(leaseToken, now.plusSeconds(LEASE_SECONDS), now);

		payouts.flush();

		// 기존 회원·수령 계좌·동의를 그대로 재사용한다.
		return execution(payout, leaseToken, true);
	}

	private InsurancePayoutPlan.Execute execution(InsurancePayout payout, String leaseToken, boolean recovery) {
		long payoutId = Objects.requireNonNull(payout.getId());

		WonbankClaimPayoutRequest request = new WonbankClaimPayoutRequest(payoutId,
			Objects.requireNonNull(payout.getExternalMemberId()), Objects.requireNonNull(payout.getGrantRef()),
			payout.getAmount(), payout.getPaymentAttemptNumber());
		return new InsurancePayoutPlan.Execute(payout.getClaimCaseId(), payoutId, leaseToken, recovery, request,
			Objects.requireNonNull(payout.getDestinationAccountRef()));
	}

	private long findMemberId(long claimCaseId) {
		List<Long> found = entityManager.createQuery("""
			select contract.memberId
			from ClaimCase claim, InsuranceContract contract
			where claim.id = :claimCaseId
			  and contract.id = claim.contractId
			""", Long.class).setParameter("claimCaseId", claimCaseId).getResultList();

		if (found.size() != 1) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "청구 소유 회원을 확인할 수 없습니다.");
		}

		return found.getFirst();
	}

	private void lockMember(long memberId) {
		List<Object> found = entityManager.createQuery("""
				select member
				from Member member
				where member.id = :memberId
				""", Object.class)
			.setParameter("memberId", memberId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (found.isEmpty()) {
			throw conflict("보험금을 수령할 회원을 확인할 수 없습니다.");
		}
	}

	private void lockClaim(long claimCaseId) {
		List<Object> found = entityManager.createQuery("""
				select claim
				from ClaimCase claim
				where claim.id = :claimCaseId
				""", Object.class)
			.setParameter("claimCaseId", claimCaseId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (found.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "청구를 찾을 수 없습니다.");
		}
	}

	private InsurancePayoutSource readSource(long claimCaseId) {
		List<InsurancePayoutSource> found = entityManager.createQuery("""
			select new com.wonday.insurance.payout.InsurancePayoutSource(
			    contract.memberId,
			    claim.status,
			    approval.assessmentId,
			    approval.amount
			)
			from ClaimCase claim,
			     InsuranceContract contract,
			     ClaimPayoutApproval approval
			where claim.id = :claimCaseId
			  and contract.id = claim.contractId
			  and approval.claimCaseId = claim.id
			""", InsurancePayoutSource.class).setParameter("claimCaseId", claimCaseId).getResultList();

		if (found.size() != 1) {
			throw conflict("청구의 최종 승인 근거를 확인할 수 없습니다.");
		}

		return found.getFirst();
	}

	private void validateApproval(InsurancePayout payout, InsurancePayoutSource source) {
		if (!"APPROVED".equals(source.claimStatus()) && !"PAID".equals(source.claimStatus())) {

			throw conflict("최종 승인 근거와 청구 상태를 확인해 주세요.");
		}

		if (payout.getApprovedAssessmentId() != source.assessmentId() || payout.getAmount() != source.amount()
			|| !"KRW".equals(payout.getCurrency())) {

			throw conflict("지급 건의 평가·금액·통화가 승인 근거와 다릅니다.");
		}

		if ("PAID".equals(source.claimStatus()) && payout.getStatus() != InsurancePayout.Status.PAID) {

			throw conflict("청구와 지급 건의 완료 상태가 일치하지 않습니다.");
		}
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private ResponseStatusException conflict(String message) {
		return new ResponseStatusException(HttpStatus.CONFLICT, message);
	}
}