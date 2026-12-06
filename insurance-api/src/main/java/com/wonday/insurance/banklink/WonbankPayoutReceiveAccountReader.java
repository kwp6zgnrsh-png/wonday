package com.wonday.insurance.banklink;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberRole;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WonbankPayoutReceiveAccountReader {

	private final WonbankMemberLinkRepository memberLinks;
	private final WonbankAccountLinkRepository accountLinks;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.MANDATORY)
	public WonbankPayoutReceiveAccount readForPayment(long memberId) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 보험 회원 ID가 필요합니다.");
		}

		lockAndValidateMember(memberId);

		WonbankMemberLink memberLink = memberLinks.findLockedByMemberId(memberId)
			.orElseThrow(() -> new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_MEMBER_LINK_REQUIRED",
				"먼저 원뱅킹 회원 연결을 완료해 주세요."));

		// 기존 영속성 컨텍스트에 남은 값 대신 잠금 후 DB 값을 읽는다.
		entityManager.refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);

		WonbankAccountLink accountLink = accountLinks.findForUpdateByMemberIdAndPurpose(memberId,
			Purpose.PAYOUT_RECEIVE).orElseThrow(this::accountRequired);

		entityManager.refresh(accountLink, LockModeType.PESSIMISTIC_WRITE);

		if (!accountLink.isConfigured()) {
			throw accountRequired();
		}

		if (memberLink.getMemberId() != memberId || accountLink.getMemberId() != memberId || memberLink.getId() == null
			|| accountLink.getMemberLinkId() != memberLink.getId().longValue()
			|| accountLink.getPurpose() != Purpose.PAYOUT_RECEIVE || !"v1".equals(accountLink.getConsentVersion())) {

			throw new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_PAYOUT_ACCOUNT_INVALID",
				"보험금 수령 계좌 연결을 다시 확인해 주세요.");
		}

		// 잠금 대기 중 만료됐을 수도 있으므로 잠금을 얻은 뒤 판단한다.
		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime expiresAt = accountLink.getExpiresAt();

		if (expiresAt != null && !expiresAt.isAfter(nowUtc)) {
			throw new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_PAYOUT_GRANT_EXPIRED",
				"보험금 수령 동의가 만료되었습니다. 새 동의를 연결해 주세요.");
		}

		return new WonbankPayoutReceiveAccount(memberId, accountLink.getAccountRef(), accountLink.getGrantRef());
	}

	private void lockAndValidateMember(long memberId) {
		List<Object> locked = entityManager.createQuery("""
				select member
				from Member member
				where member.id = :memberId
				""", Object.class)
			.setParameter("memberId", memberId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (locked.isEmpty()) {
			throw new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_PAYOUT_MEMBER_INVALID",
				"보험금을 수령할 회원을 확인할 수 없습니다.");
		}

		// 엔티티 캐시의 역할 값 대신 DB의 현재 역할을 조회한다.
		List<MemberRole> roles = entityManager.createQuery("""
			select member.role
			from Member member
			where member.id = :memberId
			""", MemberRole.class).setParameter("memberId", memberId).getResultList();

		if (roles.size() != 1 || roles.getFirst() != MemberRole.WORKER) {
			throw new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_PAYOUT_MEMBER_INVALID",
				"보험금을 수령할 근로자 회원을 확인해 주세요.");
		}
	}

	private WonbankAccountLinkException accountRequired() {
		return new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_PAYOUT_ACCOUNT_REQUIRED",
			"보험금 수령 계좌를 먼저 연결해 주세요.");
	}
}