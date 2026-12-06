package com.wonday.insurance.banklink;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankAccountLinkRevokeService {

	private final MemberAccessService members;
	private final WonbankAccountLinkRepository accountLinks;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void revoke(long memberId, Purpose purpose) {
		if (purpose == null) {
			throw new WonbankAccountLinkException(HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT_LINK_REQUEST",
				"계좌 사용 목적을 확인해 주세요.");
		}

		// 등록 서비스와 동일하게 회원 행을 먼저 잠근다.
		members.lockWorker(memberId);

		// 잠금 후 현재 회원 권한을 다시 확인한다.
		members.requireWorker(memberId);

		Optional<WonbankAccountLink> existing = accountLinks.findForUpdateByMemberIdAndPurpose(memberId, purpose);

		// 없는 설정의 해제도 성공으로 처리한다.
		if (existing.isEmpty()) {
			return;
		}

		WonbankAccountLink accountLink = existing.get();

		entityManager.refresh(accountLink, LockModeType.PESSIMISTIC_WRITE);

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		accountLink.unlink(nowUtc);

		accountLinks.flush();
	}
}