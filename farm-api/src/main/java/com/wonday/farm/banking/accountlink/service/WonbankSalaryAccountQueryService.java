package com.wonday.farm.banking.accountlink.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.accountlink.dto.WonbankSalaryAccountResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.repository.WonbankAccountLinkRepository;
import com.wonday.farm.member.MemberRole;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@Service
public class WonbankSalaryAccountQueryService {

	private final WonbankAccountLinkRepository accountLinks;
	private final EntityManager entityManager;
	private final Clock clock;

	public WonbankSalaryAccountQueryService(WonbankAccountLinkRepository accountLinks, EntityManager entityManager,
		@Qualifier("farmWonbankClock") Clock clock) {
		this.accountLinks = accountLinks;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public WonbankSalaryAccountResponse findMine(long memberId) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 회원 ID가 필요합니다.");
		}

		// 역할·회원 버전과 계좌 설정을 같은 DB 스냅샷으로 읽는다.
		List<Object[]> members = entityManager.createQuery("""
			select member.role, member.salaryAccountVersion
			from Member member
			where member.id = :memberId
			""", Object[].class).setParameter("memberId", memberId).getResultList();

		if (members.size() != 1) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인한 회원을 확인할 수 없습니다.");
		}

		Object[] member = members.getFirst();

		String role = (String)member[0];
		long version = ((Number)member[1]).longValue();

		Purpose purpose;

		if ("EMPLOYER".equals(role)) {
			purpose = Purpose.forRole(MemberRole.EMPLOYER);
		} else if ("WORKER".equals(role)) {
			purpose = Purpose.forRole(MemberRole.WORKER);
		} else {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "고용주와 근로자만 급여 계좌 연결을 조회할 수 있습니다.");
		}

		Optional<WonbankAccountLink> found = accountLinks.findByMemberIdAndPurpose(memberId, purpose);

		if (found.isEmpty()) {
			return WonbankSalaryAccountResponse.none(purpose, version);
		}

		WonbankAccountLink link = found.orElseThrow();

		entityManager.refresh(link);

		if (!link.isConfigured()) {
			return WonbankSalaryAccountResponse.none(purpose, version);
		}

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime expiresAt = link.getExpiresAt();

		boolean expired = expiresAt != null && !expiresAt.isAfter(now);

		return new WonbankSalaryAccountResponse(true, expired, purpose, version, link.getAccountRef(),
			link.getGrantRef(), link.getConsentVersion(), expiresAt == null ? null : korea(expiresAt),
			korea(link.getVerifiedAt()));
	}

	private static OffsetDateTime korea(LocalDateTime value) {
		return value.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9));
	}
}