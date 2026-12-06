package com.wonday.insurance.banklink;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberAccessService;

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

	private WonbankAccountLinkException accountRequired() {
		return new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_PREMIUM_ACCOUNT_REQUIRED",
			"보험료 출금 계좌를 먼저 연결해 주세요.");
	}
}