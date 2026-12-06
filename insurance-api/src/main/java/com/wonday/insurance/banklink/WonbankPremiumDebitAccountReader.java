package com.wonday.insurance.banklink;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.member.MemberRole;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WonbankPremiumDebitAccountReader {

	private final MemberAccessService members;
	private final WonbankMemberLinkRepository memberLinks;
	private final WonbankAccountLinkRepository accountLinks;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.MANDATORY)
	public WonbankPremiumDebitAccount readForPayment(long memberId) {
		// 수납 준비 서비스에서도 회원을 먼저 잠그는 순서를 유지한다.
		members.lockWorker(memberId);
		members.requireWorker(memberId);

		WonbankMemberLink memberLink = memberLinks.findLockedByMemberId(memberId)
			.orElseThrow(() -> new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_MEMBER_LINK_REQUIRED",
				"먼저 원뱅킹 회원 연결을 완료해 주세요."));

		entityManager.refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);

		WonbankAccountLink accountLink = accountLinks.findForUpdateByMemberIdAndPurpose(memberId,
			Purpose.PREMIUM_PAYMENT).orElseThrow(this::accountRequired);

		entityManager.refresh(accountLink, LockModeType.PESSIMISTIC_WRITE);

		if (!accountLink.isConfigured()) {
			throw accountRequired();
		}

		if (memberLink.getMemberId() != memberId || accountLink.getMemberId() != memberId
			|| accountLink.getMemberLinkId() != memberLink.getId()
			|| accountLink.getPurpose() != Purpose.PREMIUM_PAYMENT || !"v1".equals(accountLink.getConsentVersion())) {
			throw new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_ACCOUNT_SETTING_INVALID",
				"보험료 출금 계좌 연결을 다시 확인해 주세요.");
		}

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime expiresAt = accountLink.getExpiresAt();

		if (expiresAt != null && !expiresAt.isAfter(nowUtc)) {
			throw new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_ACCOUNT_GRANT_EXPIRED",
				"보험료 출금 동의가 만료되었습니다. 새 동의를 연결해 주세요.");
		}

		return new WonbankPremiumDebitAccount(memberId, accountLink.getAccountRef(), accountLink.getGrantRef());
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<WonbankPremiumDebitAccount> findReplacementForPayment(
		long memberId,
		String previousGrantRef
	) {
		// 계좌 연결 변경과 동일하게 회원 행을 먼저 잠근다.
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

		LocalDateTime now = LocalDateTime.ofInstant(
			clock.instant(),
			ZoneOffset.UTC
		).truncatedTo(ChronoUnit.MICROS);

		// 값 프로젝션으로 현재 설정을 읽는다.
		// 새 동의가 없다는 이유로 예외를 던져 결과 저장 트랜잭션을
		// rollback-only 상태로 만들지 않는다.
		List<WonbankPremiumDebitAccount> found = entityManager.createQuery("""
				select new com.wonday.insurance.banklink.WonbankPremiumDebitAccount(
					account.memberId,
					account.accountRef,
					account.grantRef
				)
				from WonbankAccountLink account,
				     WonbankMemberLink link,
				     Member member
				where account.memberId = :memberId
				  and member.id = account.memberId
				  and member.role = :role
				  and account.memberLinkId = link.id
				  and link.memberId = account.memberId
				  and account.purpose = :purpose
				  and account.unlinkedAt is null
				  and account.consentVersion = 'v1'
				  and account.grantRef <> :previousGrantRef
				  and (
					account.expiresAt is null
					or account.expiresAt > :now
				  )
				""", WonbankPremiumDebitAccount.class)
			.setParameter("memberId", memberId)
			.setParameter("role", MemberRole.WORKER)
			.setParameter("purpose", Purpose.PREMIUM_PAYMENT)
			.setParameter("previousGrantRef", previousGrantRef)
			.setParameter("now", now)
			.getResultList();

		return found.stream().findFirst();
	}

	private WonbankAccountLinkException accountRequired() {
		return new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_PREMIUM_ACCOUNT_REQUIRED",
			"보험료 출금 계좌를 먼저 연결해 주세요.");
	}
}