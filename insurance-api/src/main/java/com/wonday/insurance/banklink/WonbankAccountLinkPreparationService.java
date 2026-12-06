package com.wonday.insurance.banklink;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationRequest;
import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankAccountLinkPreparationService {

	private final MemberAccessService members;
	private final WonbankMemberLinkRepository memberLinks;
	private final WonbankAccountLinkRepository accountLinks;
	private final EntityManager entityManager;

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public WonbankAccountLinkPreparation prepare(long memberId, Purpose purpose, String accountRef, String grantRef) {
		members.requireWorker(memberId);

		WonbankAccountGrantVerificationRequest request = createRequest(memberId, purpose, accountRef, grantRef);

		WonbankMemberLink memberLink = memberLinks.findByMemberId(memberId)
			.orElseThrow(() -> new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_MEMBER_LINK_REQUIRED",
				"먼저 원뱅킹 회원 연결을 완료해 주세요."));

		// 요청 영속성 컨텍스트에 남은 이전 값을 사용하지 않는다.
		entityManager.refresh(memberLink);

		Optional<WonbankAccountLink> existing = accountLinks.findByMemberIdAndPurpose(memberId, request.scope());

		Long expectedVersion = null;

		if (existing.isPresent()) {
			WonbankAccountLink accountLink = existing.get();

			entityManager.refresh(accountLink);

			expectedVersion = accountLink.getVersion();
		}

		return new WonbankAccountLinkPreparation(memberId, memberLink.getId(), memberLink.getWonbankLinkId(),
			memberLink.getWonbankCustomerRef(), request, expectedVersion);
	}

	private WonbankAccountGrantVerificationRequest createRequest(long memberId, Purpose purpose, String accountRef,
		String grantRef) {
		if (purpose == null) {
			throw invalidRequest();
		}

		try {
			return new WonbankAccountGrantVerificationRequest(Long.toString(memberId), accountRef, grantRef, purpose);
		} catch (IllegalArgumentException exception) {
			throw invalidRequest();
		}
	}

	private WonbankAccountLinkException invalidRequest() {
		return new WonbankAccountLinkException(HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT_LINK_REQUEST",
			"계좌 사용 목적과 계좌·동의 정보를 확인해 주세요.");
	}
}