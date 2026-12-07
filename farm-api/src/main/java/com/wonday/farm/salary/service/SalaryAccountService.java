package com.wonday.farm.salary.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.repository.WonbankAccountLinkRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.crypto.SalaryAccountCrypto;
import com.wonday.farm.salary.dto.SalaryAccountRequest;
import com.wonday.farm.salary.dto.SalaryAccountResponse;
import com.wonday.farm.salary.entity.MemberSalaryAccount;
import com.wonday.farm.salary.exception.SalaryAccountException;
import com.wonday.farm.salary.repository.MemberSalaryAccountRepository;
import com.wonday.farm.salary.validation.SalaryAccountValidator;
import com.wonday.farm.salary.validation.SalaryAccountValidator.NormalizedAccount;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
public class SalaryAccountService {

	private final MemberRepository members;
	private final MemberSalaryAccountRepository accounts;
	private final SalaryAccountCrypto crypto;
	private final Clock clock;
	private final WonbankAccountLinkRepository accountLinks;
	private final EntityManager entityManager;

	public SalaryAccountService(MemberRepository members, MemberSalaryAccountRepository accounts,
		SalaryAccountCrypto crypto, @Qualifier("jobClock") Clock clock, WonbankAccountLinkRepository accountLinks,
		EntityManager entityManager) {
		this.members = members;
		this.accounts = accounts;
		this.crypto = crypto;
		this.clock = clock;
		this.accountLinks = accountLinks;
		this.entityManager = entityManager;
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public SalaryAccountResponse findMine(long memberId) {
		Member member = requireMember(memberId, false);

		Optional<MemberSalaryAccount> found = accounts.findById(memberId);

		if (found.isEmpty()) {
			return new SalaryAccountResponse(false, null, null, null, member.salaryAccountVersion());
		}

		MemberSalaryAccount account = found.orElseThrow();
		entityManager.refresh(account);

		return response(member, account);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public SalaryAccountResponse replace(long memberId, SalaryAccountRequest request) {
		NormalizedAccount input = validate(request);

		Member member = requireMember(memberId, true);
		requireVersion(member, request.version().longValue());

		List<WonbankAccountLink> links = lockAccountLinks(memberId);

		crypto.requireConfigured();

		LocalDateTime now = nowUtc();

		String ciphertext = crypto.encrypt(memberId, input.bankCode(), input.accountNumber());

		Optional<MemberSalaryAccount> existing = accounts.findById(memberId);

		MemberSalaryAccount account;

		if (existing.isPresent()) {
			account = existing.orElseThrow();

			entityManager.refresh(account, LockModeType.PESSIMISTIC_WRITE);

			account.replace(input.bankCode(), ciphertext, input.accountHolderName(), now);
		} else {
			account = new MemberSalaryAccount(memberId, input.bankCode(), ciphertext, input.accountHolderName(), now);
		}

		// 원뱅킹 검증 없이 계좌번호를 변경했다면 기존 동의 설정은 해제한다.
		for (WonbankAccountLink link : links) {
			link.unlink(now);
		}

		member.advanceSalaryAccountVersion();

		MemberSalaryAccount saved = accounts.saveAndFlush(account);
		accountLinks.flush();
		members.flush();

		return response(member, saved);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void remove(long memberId, long expectedVersion) {
		if (expectedVersion < 0) {
			throw SalaryAccountException.invalid();
		}

		Member member = requireMember(memberId, true);

		Optional<MemberSalaryAccount> account = accounts.findById(memberId);
		List<WonbankAccountLink> links = lockAccountLinks(memberId);

		boolean hasConfiguredLink = links.stream().anyMatch(WonbankAccountLink::isConfigured);

		// 이미 모두 해제됐으면 반복 삭제는 성공으로 처리한다.
		if (account.isEmpty() && !hasConfiguredLink) {
			return;
		}

		requireVersion(member, expectedVersion);

		if (account.isPresent()) {
			accounts.delete(account.orElseThrow());
		}

		LocalDateTime now = nowUtc();

		for (WonbankAccountLink link : links) {
			link.unlink(now);
		}

		member.advanceSalaryAccountVersion();

		accounts.flush();
		accountLinks.flush();
		members.flush();
	}

	private Member requireMember(long memberId, boolean lock) {
		if (memberId <= 0) {
			throw SalaryAccountException.forbidden();
		}

		Member member = (lock ? members.findByIdForSalaryAccountUpdate(memberId) :
			members.findById(memberId)).orElseThrow(SalaryAccountException::forbidden);

		if (lock) {
			entityManager.refresh(member, LockModeType.PESSIMISTIC_WRITE);
		} else {
			entityManager.refresh(member);
		}

		MemberRole role = member.memberRole().orElse(null);

		if (role != MemberRole.WORKER && role != MemberRole.EMPLOYER) {
			throw SalaryAccountException.forbidden();
		}

		return member;
	}

	private List<WonbankAccountLink> lockAccountLinks(long memberId) {
		List<WonbankAccountLink> links = accountLinks.findByMemberIdOrderByPurposeAsc(memberId);

		for (WonbankAccountLink link : links) {
			entityManager.refresh(link, LockModeType.PESSIMISTIC_WRITE);
		}

		return links;
	}

	private NormalizedAccount validate(SalaryAccountRequest request) {
		if (request == null || request.version() == null || request.version().longValue() < 0
			|| request.accountRef() != null || request.grantRef() != null) {

			throw SalaryAccountException.invalid();
		}

		try {
			return SalaryAccountValidator.normalize(request.bankCode(), request.accountNumber(),
				request.accountHolderName());
		} catch (IllegalArgumentException exception) {
			throw SalaryAccountException.invalid();
		}
	}

	private void requireVersion(Member member, long expected) {
		if (member.salaryAccountVersion() != expected) {
			throw SalaryAccountException.conflict();
		}

		if (member.salaryAccountVersion() == Long.MAX_VALUE) {
			throw SalaryAccountException.unavailable();
		}
	}

	private SalaryAccountResponse response(Member member, MemberSalaryAccount account) {
		String masked = crypto.maskedAccountNumber(member.getId().longValue(), account.bankCode(),
			account.ciphertextForDecryption());

		return new SalaryAccountResponse(true, account.bankCode(), masked, account.accountHolderName(),
			member.salaryAccountVersion());
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}