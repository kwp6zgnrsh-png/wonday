package com.wonday.insurance.payout;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankClaimPayoutRequest;
import com.wonday.insurance.banking.WonbankClaimPayoutResolutionResponse;
import com.wonday.insurance.banking.WonbankClaimPayoutResponse;
import com.wonday.insurance.claim.ClaimPayoutCompletionService;
import com.wonday.insurance.payout.InsurancePayoutPlan.Execute;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class InsurancePayoutResultStore {

	private final InsurancePayoutRepository payouts;
	private final ClaimPayoutCompletionService claimCompletion;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean complete(Execute plan, WonbankClaimPayoutResponse response) {
		Objects.requireNonNull(plan, "지급 실행 계획이 필요합니다.");
		Objects.requireNonNull(response, "지급 성공 결과가 필요합니다.");

		InsurancePayout payout = lockAndValidate(plan);

		LocalDateTime now = nowUtc();

		if (payout.getStatus() != InsurancePayout.Status.PAID && !ownsLease(payout, plan, now)) {

			// 선점이 인계됐거나 만료된 작업자는 결과를 변경하지 않는다.
			return false;
		}

		// 이미 PAID이면 동일 결과인지 검사하고 기존 값은 유지한다.
		payout.completePayment(plan.leaseToken(), response, now);

		claimCompletion.complete(payout.getClaimCaseId(), payout.getApprovedAssessmentId(), response.transactionRef(),
			now);

		// 청구·이력 저장까지 성공해야 지급 완료도 함께 커밋된다.
		payouts.flush();

		return true;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean defer(Execute plan, String errorCode, long retryAfterSeconds) {
		Objects.requireNonNull(plan, "지급 실행 계획이 필요합니다.");

		if (retryAfterSeconds <= 0 || retryAfterSeconds > 86_400L) {
			throw new IllegalArgumentException("재확인 간격은 1~86400초여야 합니다.");
		}

		InsurancePayout payout = lockAndValidate(plan);
		LocalDateTime now = nowUtc();

		if (!ownsLease(payout, plan, now)) {
			// 완료된 지급이나 다른 작업자의 선점은 변경하지 않는다.
			return false;
		}

		payout.deferConfirmation(plan.leaseToken(), errorCode, now.plusSeconds(retryAfterSeconds), now);

		payouts.flush();

		return true;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void completeFromCallback(long payoutId, WonbankClaimPayoutResponse response) {
		Objects.requireNonNull(response, "지급 성공 결과가 필요합니다.");

		if (payoutId <= 0 || response.payoutId() != payoutId) {
			throw new IllegalArgumentException("콜백 지급 ID가 일치하지 않습니다.");
		}

		List<Object[]> owners = entityManager.createQuery("""
			select payout.claimCaseId, contract.memberId
			from InsurancePayout payout,
			     ClaimCase claim,
			     InsuranceContract contract
			where payout.id = :payoutId
			  and claim.id = payout.claimCaseId
			  and contract.id = claim.contractId
			""", Object[].class).setParameter("payoutId", payoutId).getResultList();

		if (owners.size() != 1) {
			throw new IllegalStateException("콜백의 지급 건과 소유 회원을 확인할 수 없습니다.");
		}

		Object[] owner = owners.getFirst();

		long claimCaseId = ((Number)owner[0]).longValue();
		long memberId = ((Number)owner[1]).longValue();

		// 기존 지급 준비·결과 저장과 동일한 잠금 순서를 사용한다.
		lockMember(memberId);
		lockClaim(claimCaseId);

		InsurancePayout payout = payouts.findForUpdateByClaimCaseId(claimCaseId)
			.orElseThrow(() -> new IllegalStateException("콜백을 반영할 지급 건이 없습니다."));

		entityManager.refresh(payout, LockModeType.PESSIMISTIC_WRITE);

		if (!Objects.equals(payout.getId(), payoutId) || !Long.toString(memberId)
			.equals(payout.getExternalMemberId())) {

			throw new IllegalStateException("콜백 지급 건의 소유 관계가 일치하지 않습니다.");
		}

		validateSource(payout, memberId);

		// 금액·수령 계좌·기존 성공 결과의 일치 여부는 엔티티에서 검사한다.
		payout.completeFromCallback(response);

		claimCompletion.complete(payout.getClaimCaseId(), payout.getApprovedAssessmentId(), response.transactionRef(),
			nowUtc());

		payouts.flush();
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean allowNextAttempt(Execute plan, WonbankClaimPayoutResolutionResponse resolution) {
		Objects.requireNonNull(plan, "지급 실행 계획이 필요합니다.");
		Objects.requireNonNull(resolution, "원뱅킹 지급 시도 정리 결과가 필요합니다.");

		if (resolution.status() != WonbankClaimPayoutResolutionResponse.Status.RETRY_ALLOWED
			|| resolution.payoutId() != plan.payoutId() || resolution.attemptNumber() != plan.request()
			.attemptNumber()) {

			throw new IllegalArgumentException("지급 실행 계획과 재시도 허용 결과가 일치하지 않습니다.");
		}

		Long nextAttemptNumber = resolution.nextAttemptNumber();

		if (nextAttemptNumber == null) {
			throw new IllegalArgumentException("다음 지급 시도 번호가 필요합니다.");
		}

		InsurancePayout payout = lockAndValidate(plan);
		LocalDateTime now = nowUtc();

		if (!ownsLease(payout, plan, now)) {
			return false;
		}

		payout.allowNextPaymentAttempt(plan.leaseToken(), plan.request().attemptNumber(), nextAttemptNumber.longValue(),
			now);

		payouts.flush();

		return true;
	}

	private InsurancePayout lockAndValidate(Execute plan) {
		WonbankClaimPayoutRequest request = plan.request();

		if (plan.payoutId() != request.payoutId()) {
			throw new IllegalArgumentException("실행 계획과 요청의 지급 ID가 다릅니다.");
		}

		long memberId = Long.parseLong(request.externalMemberId());

		// 지급 준비와 같은 회원 → 청구 → 지급 건 순서로 잠근다.
		lockMember(memberId);
		lockClaim(plan.claimCaseId());

		InsurancePayout payout = payouts.findForUpdateByClaimCaseId(plan.claimCaseId())
			.orElseThrow(() -> new IllegalStateException("지급 결과를 반영할 지급 건이 없습니다."));

		entityManager.refresh(payout, LockModeType.PESSIMISTIC_WRITE);

		if (!Objects.equals(payout.getId(), plan.payoutId()) || payout.getAmount() != request.amount()
			|| payout.getPaymentAttemptNumber() != request.attemptNumber() || !Objects.equals(
			payout.getExternalMemberId(), request.externalMemberId()) || !Objects.equals(payout.getGrantRef(),
			request.grantRef()) || !Objects.equals(payout.getDestinationAccountRef(), plan.destinationAccountRef())) {

			throw new IllegalStateException("지급 실행 계획이 저장된 요청 정보와 다릅니다.");
		}

		validateSource(payout, memberId);

		return payout;
	}

	private void validateSource(InsurancePayout payout, long memberId) {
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
			""", InsurancePayoutSource.class).setParameter("claimCaseId", payout.getClaimCaseId()).getResultList();

		if (found.size() != 1) {
			throw new IllegalStateException("지급 결과의 승인 근거를 확인할 수 없습니다.");
		}

		InsurancePayoutSource source = found.getFirst();

		if (source.memberId() != memberId || source.assessmentId() != payout.getApprovedAssessmentId()
			|| source.amount() != payout.getAmount() || (!"APPROVED".equals(source.claimStatus()) && !"PAID".equals(
			source.claimStatus()))) {

			throw new IllegalStateException("지급 결과의 소유 회원·승인 근거·청구 상태가 일치하지 않습니다.");
		}

		if ("PAID".equals(source.claimStatus()) && payout.getStatus() != InsurancePayout.Status.PAID) {

			throw new IllegalStateException("청구와 지급 건의 완료 상태가 일치하지 않습니다.");
		}
	}

	private boolean ownsLease(InsurancePayout payout, Execute plan, LocalDateTime now) {
		LocalDateTime leaseUntil = payout.getLeaseUntil();

		return payout.getStatus() == InsurancePayout.Status.CONFIRMING && plan.leaseToken()
			.equals(payout.getLeaseToken()) && leaseUntil != null && now.isBefore(leaseUntil);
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
			throw new IllegalStateException("지급 결과의 소유 회원이 없습니다.");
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
			throw new IllegalStateException("지급 결과를 반영할 청구가 없습니다.");
		}
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}