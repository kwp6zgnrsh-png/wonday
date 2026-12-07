package com.wonday.farm.banking.accountlink.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationRequest;
import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.exception.WonbankAccountLinkException;
import com.wonday.farm.banking.accountlink.repository.WonbankAccountLinkRepository;
import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.crypto.SalaryAccountCrypto;
import com.wonday.farm.salary.dto.SalaryAccountResponse;
import com.wonday.farm.salary.entity.MemberSalaryAccount;
import com.wonday.farm.salary.repository.MemberSalaryAccountRepository;
import com.wonday.farm.salary.validation.SalaryAccountValidator.NormalizedAccount;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
class WonbankAccountLinkStore {

	private final MemberRepository members;
	private final MemberSalaryAccountRepository accounts;
	private final WonbankMemberLinkRepository memberLinks;
	private final WonbankAccountLinkRepository accountLinks;
	private final SalaryAccountCrypto crypto;
	private final EntityManager entityManager;
	private final Clock clock;

	WonbankAccountLinkStore(MemberRepository members, MemberSalaryAccountRepository accounts,
		WonbankMemberLinkRepository memberLinks, WonbankAccountLinkRepository accountLinks, SalaryAccountCrypto crypto,
		EntityManager entityManager, @Qualifier("farmWonbankClock") Clock clock) {
		this.members = members;
		this.accounts = accounts;
		this.memberLinks = memberLinks;
		this.accountLinks = accountLinks;
		this.crypto = crypto;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public SalaryAccountResponse save(WonbankAccountLinkPreparation plan,
		WonbankAccountGrantVerificationResponse verified) {
		Objects.requireNonNull(plan, "계좌 연결 준비 결과가 필요합니다.");
		Objects.requireNonNull(verified, "원뱅킹 검증 결과가 필요합니다.");

		validateResponse(plan, verified);

		Member member = members.findByIdForSalaryAccountUpdate(plan.memberId())
			.orElseThrow(() -> conflict("회원 정보를 다시 확인해 주세요."));

		entityManager.refresh(member, LockModeType.PESSIMISTIC_WRITE);

		MemberRole role = member.memberRole().orElseThrow(() -> conflict("회원 역할이 변경되었습니다."));

		if (Purpose.forRole(role) != plan.request().scope() || member.salaryAccountVersion() != plan.memberVersion()) {

			throw conflict("검증 중 회원 또는 계좌 설정이 변경되었습니다. 다시 조회해 주세요.");
		}

		if (member.salaryAccountVersion() == Long.MAX_VALUE) {
			throw new WonbankAccountLinkException(HttpStatus.SERVICE_UNAVAILABLE, "ACCOUNT_VERSION_UNAVAILABLE",
				"현재 계좌 설정을 변경할 수 없습니다.");
		}

		WonbankMemberLink memberLink = memberLinks.findLockedByMemberId(plan.memberId())
			.orElseThrow(() -> conflict("원뱅킹 회원 연결이 변경되었습니다."));

		entityManager.refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);

		if (!Objects.equals(memberLink.getId(), plan.memberLinkId())
			|| memberLink.getVersion() != plan.memberLinkVersion()
			|| memberLink.getWonbankLinkId() != plan.wonbankLinkId() || !memberLink.getVerifiedAccountRef()
			.equals(plan.request().accountRef())) {

			throw conflict("검증 중 원뱅킹 인증 정보가 변경되었습니다. 다시 시도해 주세요.");
		}

		Optional<WonbankAccountLink> existing = accountLinks.findLockedByMemberIdAndPurpose(plan.memberId(),
			plan.request().scope());

		if (existing.isPresent()) {
			WonbankAccountLink link = existing.orElseThrow();

			entityManager.refresh(link, LockModeType.PESSIMISTIC_WRITE);

			if (plan.accountLinkVersion() == null || link.getVersion() != plan.accountLinkVersion().longValue()
				|| link.getMemberLinkId() != plan.memberLinkId()) {

				throw conflict("검증 중 급여 계좌 동의 설정이 변경되었습니다.");
			}
		} else if (plan.accountLinkVersion() != null) {
			throw conflict("검증 중 급여 계좌 동의 설정이 변경되었습니다.");
		}

		LocalDateTime now = nowUtc();

		LocalDateTime checkedAt = verified.checkedAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		LocalDateTime expiresAt = verified.expiresAt() == null ? null :
			verified.expiresAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		// 외부 검증 이후 DB 잠금을 기다리는 동안 만료됐을 수도 있다.
		if (expiresAt != null && !expiresAt.isAfter(now)) {
			throw conflict("계좌 동의가 만료되었습니다. 새 동의를 연결해 주세요.");
		}

		if (existing.isPresent()) {
			existing.orElseThrow()
				.replace(verified.accountRef(), verified.grantRef(), verified.consentVersion(), expiresAt, checkedAt,
					now);
		} else {
			accountLinks.save(
				WonbankAccountLink.create(plan.memberId(), plan.memberLinkId(), verified.scope(), verified.accountRef(),
					verified.grantRef(), verified.consentVersion(), expiresAt, checkedAt, now));
		}

		// 역할이 바뀐 회원의 이전 용도 설정이 남아 있다면 해제한다.
		for (WonbankAccountLink other : accountLinks.findByMemberIdOrderByPurposeAsc(plan.memberId())) {

			if (other.getPurpose() == plan.request().scope()) {
				continue;
			}

			entityManager.refresh(other, LockModeType.PESSIMISTIC_WRITE);
			other.unlink(now);
		}

		NormalizedAccount input = plan.account();

		String ciphertext = crypto.encrypt(plan.memberId(), input.bankCode(), input.accountNumber());

		Optional<MemberSalaryAccount> currentAccount = accounts.findById(plan.memberId());

		MemberSalaryAccount account;

		if (currentAccount.isPresent()) {
			account = currentAccount.orElseThrow();

			entityManager.refresh(account, LockModeType.PESSIMISTIC_WRITE);

			account.replace(input.bankCode(), ciphertext, input.accountHolderName(), now);
		} else {
			account = new MemberSalaryAccount(plan.memberId(), input.bankCode(), ciphertext, input.accountHolderName(),
				now);
		}

		member.advanceSalaryAccountVersion();

		accounts.saveAndFlush(account);
		accountLinks.flush();
		members.flush();

		String masked = crypto.maskedAccountNumber(plan.memberId(), account.bankCode(),
			account.ciphertextForDecryption());

		return new SalaryAccountResponse(true, account.bankCode(), masked, account.accountHolderName(),
			member.salaryAccountVersion());
	}

	private void validateResponse(WonbankAccountLinkPreparation plan,
		WonbankAccountGrantVerificationResponse verified) {
		WonbankAccountGrantVerificationRequest request = plan.request();

		if (!Long.toString(plan.memberId()).equals(request.externalMemberId())
			|| verified.linkId() != plan.wonbankLinkId() || !verified.externalMemberId()
			.equals(request.externalMemberId()) || !verified.accountRef().equals(request.accountRef())
			|| !verified.grantRef().equals(request.grantRef()) || verified.scope() != request.scope() || !"v1".equals(
			verified.consentVersion())) {

			throw new IllegalArgumentException("계좌 연결 준비 정보와 원뱅킹 검증 결과가 다릅니다.");
		}
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private static WonbankAccountLinkException conflict(String message) {
		return new WonbankAccountLinkException(HttpStatus.CONFLICT, "ACCOUNT_LINK_CONFLICT", message);
	}
}