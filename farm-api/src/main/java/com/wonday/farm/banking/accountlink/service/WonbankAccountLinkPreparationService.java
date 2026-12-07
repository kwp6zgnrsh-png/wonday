package com.wonday.farm.banking.accountlink.service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationRequest;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.exception.WonbankAccountLinkException;
import com.wonday.farm.banking.accountlink.repository.WonbankAccountLinkRepository;
import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.banking.onewon.crypto.WonbankOneWonRequestCrypto;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.dto.SalaryAccountRequest;
import com.wonday.farm.salary.validation.SalaryAccountValidator;
import com.wonday.farm.salary.validation.SalaryAccountValidator.NormalizedAccount;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankAccountLinkPreparationService {

	private final MemberRepository members;
	private final WonbankMemberLinkRepository memberLinks;
	private final WonbankAccountLinkRepository accountLinks;
	private final WonbankOneWonRequestCrypto requestCrypto;
	private final EntityManager entityManager;

	@Transactional(
		propagation = Propagation.REQUIRES_NEW,
		isolation = Isolation.READ_COMMITTED
	)
	public WonbankAccountLinkPreparation prepare(
		long memberId,
		SalaryAccountRequest input
	) {
		if (memberId <= 0
			|| input == null
			|| input.version() == null
			|| input.version().longValue() < 0
			|| input.accountRef() == null
			|| input.grantRef() == null) {

			throw invalid();
		}

		NormalizedAccount account = SalaryAccountValidator.normalize(
			input.bankCode(),
			input.accountNumber(),
			input.accountHolderName()
		);

		Member member = members.findByIdForSalaryAccountUpdate(memberId)
			.orElseThrow(() -> new WonbankAccountLinkException(
				HttpStatus.UNAUTHORIZED,
				"UNAUTHORIZED",
				"로그인한 농업 회원을 확인할 수 없습니다."
			));

		entityManager.refresh(member, LockModeType.PESSIMISTIC_WRITE);

		MemberRole role = member.memberRole().orElseThrow(() ->
			new WonbankAccountLinkException(
				HttpStatus.FORBIDDEN,
				"FARM_MEMBER_ROLE_REQUIRED",
				"고용주와 근로자만 급여 계좌를 연결할 수 있습니다."
			)
		);

		if (member.salaryAccountVersion() != input.version().longValue()) {
			throw conflict("계좌 설정이 변경되었습니다. 다시 조회해 주세요.");
		}

		if (member.salaryAccountVersion() == Long.MAX_VALUE) {
			throw new WonbankAccountLinkException(
				HttpStatus.SERVICE_UNAVAILABLE,
				"ACCOUNT_VERSION_UNAVAILABLE",
				"현재 계좌 설정을 변경할 수 없습니다."
			);
		}

		Purpose purpose = Purpose.forRole(role);

		WonbankAccountGrantVerificationRequest request =
			new WonbankAccountGrantVerificationRequest(
				Long.toString(memberId),
				input.accountRef(),
				input.grantRef(),
				purpose
			);

		WonbankMemberLink memberLink =
			memberLinks.findLockedByMemberId(memberId)
				.orElseThrow(() -> conflict(
					"먼저 원뱅킹 1원 인증을 완료해 주세요."
				));

		entityManager.refresh(
			memberLink,
			LockModeType.PESSIMISTIC_WRITE
		);

		if (!memberLink.getVerifiedAccountRef()
			.equals(request.accountRef())) {

			throw conflict(
				"등록할 계좌로 1원 인증을 먼저 완료해 주세요."
			);
		}

		requireVerifiedAccount(memberId, memberLink, account);

		Optional<WonbankAccountLink> existing =
			accountLinks.findLockedByMemberIdAndPurpose(
				memberId,
				purpose
			);

		Long accountLinkVersion = null;

		if (existing.isPresent()) {
			WonbankAccountLink accountLink = existing.orElseThrow();

			entityManager.refresh(
				accountLink,
				LockModeType.PESSIMISTIC_WRITE
			);

			accountLinkVersion = accountLink.getVersion();
		}

		return new WonbankAccountLinkPreparation(
			memberId,
			member.salaryAccountVersion(),
			Objects.requireNonNull(memberLink.getId()).longValue(),
			memberLink.getVersion(),
			memberLink.getWonbankLinkId(),
			accountLinkVersion,
			account,
			request
		);
	}

	private void requireVerifiedAccount(
		long memberId,
		WonbankMemberLink memberLink,
		NormalizedAccount account
	) {
		List<Object[]> proofs = entityManager.createQuery("""
			select verification.requestRef,
			       verification.startRequestCiphertext
			from WonbankOneWonVerification verification
			where verification.memberId = :memberId
			  and verification.status = :verified
			  and verification.wonbankLinkId = :wonbankLinkId
			  and verification.verifiedAccountRef = :accountRef
			  and verification.verifiedAt = :verifiedAt
			order by verification.id desc
			""", Object[].class)
			.setParameter("memberId", memberId)
			.setParameter("verified", Status.VERIFIED)
			.setParameter("wonbankLinkId", memberLink.getWonbankLinkId())
			.setParameter("accountRef", memberLink.getVerifiedAccountRef())
			.setParameter("verifiedAt", memberLink.getLastVerifiedAt())
			.setMaxResults(1)
			.getResultList();

		if (proofs.isEmpty() || proofs.getFirst()[1] == null) {
			throw conflict(
				"계좌 인증 근거를 확인할 수 없습니다. 1원 인증을 다시 진행해 주세요."
			);
		}

		Object[] proof = proofs.getFirst();

		WonbankOneWonStartRequest verifiedRequest = requestCrypto.decrypt(
			memberId,
			(String)proof[0],
			(String)proof[1]
		);

		if (!account.bankCode().equals(verifiedRequest.bankCode())
			|| !account.accountNumber().equals(
			verifiedRequest.accountNumber().replace("-", "")
		)
			|| !account.accountHolderName()
			.equals(verifiedRequest.name().strip())) {

			throw conflict(
				"입력한 은행·계좌번호·예금주가 1원 인증 정보와 다릅니다."
			);
		}
	}

	private static WonbankAccountLinkException invalid() {
		return new WonbankAccountLinkException(
			HttpStatus.BAD_REQUEST,
			"INVALID_ACCOUNT_LINK_REQUEST",
			"계좌와 원뱅킹 동의 정보를 함께 확인해 주세요."
		);
	}

	private static WonbankAccountLinkException conflict(String message) {
		return new WonbankAccountLinkException(
			HttpStatus.CONFLICT,
			"ACCOUNT_LINK_CONFLICT",
			message
		);
	}
}