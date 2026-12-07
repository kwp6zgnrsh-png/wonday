package com.wonday.farm.banking.accountlink.service;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationRequest;
import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.repository.WonbankAccountLinkRepository;
import com.wonday.farm.banking.config.WonbankProperties;
import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.banking.onewon.crypto.WonbankOneWonRequestCrypto;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.member.identity.NationalityType;
import com.wonday.farm.member.identity.testsupport.IdentityTestKeys;
import com.wonday.farm.salary.crypto.SalaryAccountCrypto;
import com.wonday.farm.salary.dto.SalaryAccountRequest;
import com.wonday.farm.salary.repository.MemberSalaryAccountRepository;
import com.wonday.farm.salary.validation.SalaryAccountValidator.NormalizedAccount;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import tools.jackson.databind.ObjectMapper;

// 이 단위 테스트의 mock 저장소는 실제 커밋·롤백·잠금 경합을 구현하지 않는다.
abstract class AccountLinkTestSupport {

	static final long MEMBER = 5L;
	static final long LINK = 11L;
	static final String REQUEST = "aaaaaaaa-1111-4111-8111-111111111111";
	static final String ACCOUNT = "bbbbbbbb-2222-4222-8222-222222222222";
	static final String GRANT = "cccccccc-3333-4333-8333-333333333333";
	static final String NUMBER = "1002123456789";
	static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 3, 0, 0, 123456000);
	static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
	final MemberRepository members = mock(MemberRepository.class);
	final MemberSalaryAccountRepository accounts = mock(MemberSalaryAccountRepository.class);
	final WonbankMemberLinkRepository memberLinks = mock(WonbankMemberLinkRepository.class);
	final WonbankAccountLinkRepository accountLinks = mock(WonbankAccountLinkRepository.class);
	final EntityManager entityManager = mock(EntityManager.class);
	final SalaryAccountCrypto accountCrypto = new SalaryAccountCrypto(IdentityTestKeys.OTHER_KEY);
	final WonbankOneWonRequestCrypto requestCrypto = new WonbankOneWonRequestCrypto(
		new WonbankProperties(false, null, null, null, null), IdentityTestKeys.ENCRYPTION_KEY, new ObjectMapper());
	@SuppressWarnings("unchecked")
	final TypedQuery<Object[]> proofs = mock(TypedQuery.class, RETURNS_SELF);
	Member member;
	WonbankMemberLink memberLink;

	@BeforeEach
	void configureMemberAndProof() {
		member = new Member("unit-member", "test-hash", "인증 회원", "01012345678", MemberRole.WORKER);
		ReflectionTestUtils.setField(member, "id", MEMBER);
		ReflectionTestUtils.setField(member, "salaryAccountVersion", 3L);
		memberLink = WonbankMemberLink.create(MEMBER, new WonbankOneWonConfirmResponse(REQUEST, "VERIFIED", 7L,
			ACCOUNT, NOW.minusMinutes(1).atOffset(ZoneOffset.UTC)));
		ReflectionTestUtils.setField(memberLink, "id", LINK);
		ReflectionTestUtils.setField(memberLink, "version", 4L);
		when(members.findByIdForSalaryAccountUpdate(MEMBER)).thenReturn(Optional.of(member));
		when(memberLinks.findLockedByMemberId(MEMBER)).thenReturn(Optional.of(memberLink));
		when(entityManager.createQuery(anyString(), eq(Object[].class))).thenReturn(proofs);
		String snapshot = requestCrypto.encrypt(MEMBER, REQUEST, proof());
		when(proofs.getResultList()).thenReturn(List.<Object[]>of(new Object[] {REQUEST, snapshot}));
	}

	WonbankOneWonStartRequest proof() {
		return new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.DOMESTIC, "01012345678",
			IdentityTestKeys.NUMBER, "020", "1002-123-456789");
	}

	SalaryAccountRequest input() {
		return new SalaryAccountRequest("020", "1002-123-456789", "인증 회원", member.salaryAccountVersion(), ACCOUNT, GRANT);
	}

	WonbankAccountLinkPreparation plan(Long existingVersion) {
		Purpose purpose = Purpose.forRole(member.memberRole().orElseThrow());
		return new WonbankAccountLinkPreparation(MEMBER, member.salaryAccountVersion(), LINK, 4L, 7L, existingVersion,
			new NormalizedAccount("020", NUMBER, "인증 회원"),
			new WonbankAccountGrantVerificationRequest("5", ACCOUNT, GRANT, purpose));
	}

	WonbankAccountGrantVerificationResponse verified(LocalDateTime expires) {
		return new WonbankAccountGrantVerificationResponse(7L, "5", REQUEST, ACCOUNT, GRANT,
			Purpose.forRole(member.memberRole().orElseThrow()), "v1", expires == null ? null : expires.atOffset(ZoneOffset.UTC),
			NOW.minusSeconds(1).atOffset(ZoneOffset.UTC));
	}

	WonbankAccountLink existing(Purpose purpose) {
		WonbankAccountLink link = WonbankAccountLink.create(MEMBER, LINK, purpose, ACCOUNT, GRANT, "v1", null,
			NOW.minusMinutes(1), NOW.minusMinutes(1));
		ReflectionTestUtils.setField(link, "version", 8L);
		return link;
	}
}
