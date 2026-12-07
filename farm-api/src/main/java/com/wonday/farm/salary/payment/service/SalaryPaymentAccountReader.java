package com.wonday.farm.salary.payment.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.repository.WonbankAccountLinkRepository;
import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException.Reason;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@Component
public class SalaryPaymentAccountReader {

	private final MemberRepository members;
	private final WonbankMemberLinkRepository memberLinks;
	private final WonbankAccountLinkRepository accountLinks;
	private final EntityManager entityManager;
	private final Clock clock;

	public SalaryPaymentAccountReader(MemberRepository members, WonbankMemberLinkRepository memberLinks,
		WonbankAccountLinkRepository accountLinks, EntityManager entityManager,
		@Qualifier("farmWonbankClock") Clock clock) {
		this.members = members;
		this.memberLinks = memberLinks;
		this.accountLinks = accountLinks;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public SalaryPaymentAccounts read(long employerId, long workerId) {
		return readCurrent(employerId, workerId);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<SalaryPaymentAccounts> findAvailable(long employerId, long workerId) {
		try {
			return Optional.of(readCurrent(employerId, workerId));
		} catch (SalaryPaymentException exception) {
			if (exception.getReason() == Reason.ACCOUNT_NOT_AVAILABLE
				|| exception.getReason() == Reason.MEMBER_NOT_ELIGIBLE) {
				// 예상 가능한 미설정 상태는 트랜잭션 경계를 넘는 예외로 전달하지 않는다.
				return Optional.empty();
			}
			throw exception;
		}
	}

	private SalaryPaymentAccounts readCurrent(long employerId, long workerId) {
		if (employerId <= 0 || workerId <= 0 || employerId == workerId) {
			throw new SalaryPaymentException(Reason.MEMBER_NOT_ELIGIBLE);
		}

		long firstId = Math.min(employerId, workerId);
		long secondId = Math.max(employerId, workerId);

		// 회원 두 명을 먼저 같은 순서로 잠근다.
		Member first = lockMember(firstId);
		Member second = lockMember(secondId);

		Member employer = firstId == employerId ? first : second;
		Member worker = firstId == workerId ? first : second;

		if (employer.memberRole().orElse(null) != MemberRole.EMPLOYER
			|| worker.memberRole().orElse(null) != MemberRole.WORKER) {
			throw new SalaryPaymentException(Reason.MEMBER_NOT_ELIGIBLE);
		}

		WonbankMemberLink firstMemberLink = lockMemberLink(firstId);
		WonbankMemberLink secondMemberLink = lockMemberLink(secondId);

		Purpose firstPurpose = firstId == employerId ? Purpose.SALARY_PAYMENT : Purpose.SALARY_RECEIVE;

		Purpose secondPurpose = secondId == employerId ? Purpose.SALARY_PAYMENT : Purpose.SALARY_RECEIVE;

		WonbankAccountLink firstAccount = lockAccount(firstId, firstPurpose);

		WonbankAccountLink secondAccount = lockAccount(secondId, secondPurpose);

		// 모든 잠금 대기가 끝난 시각을 기준으로 만료를 확인한다.
		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);

		validateAccount(firstAccount, firstMemberLink, nowUtc);
		validateAccount(secondAccount, secondMemberLink, nowUtc);

		WonbankAccountLink employerAccount = firstId == employerId ? firstAccount : secondAccount;

		WonbankAccountLink workerAccount = firstId == workerId ? firstAccount : secondAccount;

		if (employerAccount.getAccountRef().equals(workerAccount.getAccountRef()) || employerAccount.getGrantRef()
			.equals(workerAccount.getGrantRef())) {
			throw unavailableAccount();
		}

		return new SalaryPaymentAccounts(employerAccount.getAccountRef(), workerAccount.getAccountRef(),
			employerAccount.getGrantRef(), workerAccount.getGrantRef());
	}

	private Member lockMember(long memberId) {
		Member member = members.findByIdForSalaryAccountUpdate(memberId)
			.orElseThrow(() -> new SalaryPaymentException(Reason.MEMBER_NOT_ELIGIBLE));

		entityManager.refresh(member);
		return member;
	}

	private WonbankMemberLink lockMemberLink(long memberId) {
		WonbankMemberLink link = memberLinks.findLockedByMemberId(memberId).orElseThrow(this::unavailableAccount);

		entityManager.refresh(link);
		return link;
	}

	private WonbankAccountLink lockAccount(long memberId, Purpose purpose) {
		WonbankAccountLink account = accountLinks.findLockedByMemberIdAndPurpose(memberId, purpose)
			.orElseThrow(this::unavailableAccount);

		entityManager.refresh(account);
		return account;
	}

	private void validateAccount(WonbankAccountLink account, WonbankMemberLink memberLink, LocalDateTime nowUtc) {
		if (!Objects.equals(account.getMemberLinkId(), memberLink.getId())
			|| account.getMemberId() != memberLink.getMemberId() || !"v1".equals(account.getConsentVersion())
			|| !account.isUsableAt(nowUtc)) {
			throw unavailableAccount();
		}
	}

	private SalaryPaymentException unavailableAccount() {
		return new SalaryPaymentException(Reason.ACCOUNT_NOT_AVAILABLE);
	}
}