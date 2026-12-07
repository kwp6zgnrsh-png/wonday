package com.wonday.farm.salary.payment.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.repository.WonbankAccountLinkRepository;
import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException.Reason;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@DisplayName("급여 지급 계좌 Reader 단위 테스트")
class SalaryPaymentAccountReaderTest {

	private static final long EMPLOYER_ID = 10L;
	private static final long WORKER_ID = 5L;

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private static final String EMPLOYER_ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String WORKER_ACCOUNT = "22222222-2222-4222-8222-222222222222";

	private static final String EMPLOYER_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String WORKER_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String VERIFICATION_REF = "55555555-5555-4555-8555-555555555555";

	private final MemberRepository members = mock(MemberRepository.class);

	private final WonbankMemberLinkRepository memberLinks = mock(WonbankMemberLinkRepository.class);

	private final WonbankAccountLinkRepository accountLinks = mock(WonbankAccountLinkRepository.class);

	private final EntityManager entityManager = mock(EntityManager.class);

	private final Clock clock = mock(Clock.class);

	private final AtomicReference<Instant> currentTime = new AtomicReference<>(NOW);

	private SalaryPaymentAccountReader reader;

	private Member employer;
	private Member worker;
	private WonbankMemberLink employerLink;
	private WonbankMemberLink workerLink;
	private WonbankAccountLink employerAccount;
	private WonbankAccountLink workerAccount;

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenAnswer(invocation -> currentTime.get());

		reader = new SalaryPaymentAccountReader(members, memberLinks, accountLinks, entityManager, clock);

		configure(EMPLOYER_ID, WORKER_ID);
	}

	@ParameterizedTest
	@CsvSource({"10, 5", "5, 10"})
	@DisplayName("회원 ID 크기와 관계없이 고용주 출금·근로자 수령 계좌를 반환한다")
	void readsAccountsByRole(long employerId, long workerId) {
		configure(employerId, workerId);

		SalaryPaymentAccounts result = reader.read(employerId, workerId);

		assertThat(result.employerAccountRef()).isEqualTo(EMPLOYER_ACCOUNT);
		assertThat(result.workerAccountRef()).isEqualTo(WORKER_ACCOUNT);
		assertThat(result.employerGrantRef()).isEqualTo(EMPLOYER_GRANT);
		assertThat(result.workerGrantRef()).isEqualTo(WORKER_GRANT);
	}

	@Test
	@DisplayName("회원·회원 연결·계좌를 각각 회원 ID 오름차순으로 잠그고 다시 읽는다")
	void locksAndRefreshesInMemberIdOrder() {
		reader.read(EMPLOYER_ID, WORKER_ID);

		InOrder order = inOrder(members, memberLinks, accountLinks, entityManager);

		order.verify(members).findByIdForSalaryAccountUpdate(WORKER_ID);
		order.verify(entityManager).refresh(worker);
		order.verify(members).findByIdForSalaryAccountUpdate(EMPLOYER_ID);
		order.verify(entityManager).refresh(employer);

		order.verify(memberLinks).findLockedByMemberId(WORKER_ID);
		order.verify(entityManager).refresh(workerLink);
		order.verify(memberLinks).findLockedByMemberId(EMPLOYER_ID);
		order.verify(entityManager).refresh(employerLink);

		order.verify(accountLinks).findLockedByMemberIdAndPurpose(WORKER_ID, Purpose.SALARY_RECEIVE);
		order.verify(entityManager).refresh(workerAccount);

		order.verify(accountLinks).findLockedByMemberIdAndPurpose(EMPLOYER_ID, Purpose.SALARY_PAYMENT);
		order.verify(entityManager).refresh(employerAccount);
	}

	@ParameterizedTest
	@ValueSource(strings = {"EMPLOYER", "WORKER"})
	@DisplayName("고용주 또는 근로자의 현재 역할이 맞지 않으면 거절한다")
	void rejectsWrongRole(String party) {
		if ("EMPLOYER".equals(party)) {
			ReflectionTestUtils.setField(employer, "role", "WORKER");
		} else {
			ReflectionTestUtils.setField(worker, "role", "EMPLOYER");
		}

		assertFailure(Reason.MEMBER_NOT_ELIGIBLE);

		verifyNoInteractions(memberLinks);
		verifyNoInteractions(accountLinks);
	}

	@Test
	@DisplayName("잠금 후 재조회에서 변경된 회원 역할을 기준으로 거절한다")
	void usesRefreshedMemberRole() {
		doAnswer(invocation -> {
			ReflectionTestUtils.setField(employer, "role", "WORKER");
			return null;
		}).when(entityManager).refresh(employer);

		assertFailure(Reason.MEMBER_NOT_ELIGIBLE);

		verifyNoInteractions(memberLinks);
	}

	@ParameterizedTest
	@ValueSource(strings = {"EMPLOYER", "WORKER"})
	@DisplayName("어느 한쪽 계좌라도 연결이 해제돼 있으면 거절한다")
	void rejectsUnlinkedAccount(String party) {
		WonbankAccountLink target = "EMPLOYER".equals(party) ? employerAccount : workerAccount;

		target.unlink(NOW_UTC);

		assertFailure(Reason.ACCOUNT_NOT_AVAILABLE);
	}

	@Test
	@DisplayName("잠금 후 다시 읽은 계좌가 해제 상태면 거절한다")
	void usesRefreshedAccountState() {
		doAnswer(invocation -> {
			workerAccount.unlink(NOW_UTC);
			return null;
		}).when(entityManager).refresh(workerAccount);

		assertFailure(Reason.ACCOUNT_NOT_AVAILABLE);
	}

	@ParameterizedTest
	@CsvSource({"-1, false", "0, false", "1, true"})
	@DisplayName("동의 만료 직전에는 유효하고 만료 시각부터 사용할 수 없다")
	void checksExpirationBoundary(long remainingMicros, boolean expectedAvailable) {
		workerAccount = account(WORKER_ID, workerLink.getId(), Purpose.SALARY_RECEIVE, WORKER_ACCOUNT, WORKER_GRANT,
			NOW_UTC.plusNanos(remainingMicros * 1000L));

		when(accountLinks.findLockedByMemberIdAndPurpose(WORKER_ID, Purpose.SALARY_RECEIVE)).thenReturn(
			Optional.of(workerAccount));

		if (expectedAvailable) {
			assertThat(reader.read(EMPLOYER_ID, WORKER_ID).workerAccountRef()).isEqualTo(WORKER_ACCOUNT);
		} else {
			assertFailure(Reason.ACCOUNT_NOT_AVAILABLE);
		}
	}

	@Test
	@DisplayName("잠금을 기다리는 동안 만료된 동의는 거절한다")
	void checksExpirationAfterWaitingForLocks() {
		LocalDateTime expiresAt = NOW_UTC.plusSeconds(1);

		workerAccount = account(WORKER_ID, workerLink.getId(), Purpose.SALARY_RECEIVE, WORKER_ACCOUNT, WORKER_GRANT,
			expiresAt);

		when(accountLinks.findLockedByMemberIdAndPurpose(WORKER_ID, Purpose.SALARY_RECEIVE)).thenReturn(
			Optional.of(workerAccount));

		doAnswer(invocation -> {
			currentTime.set(NOW.plusSeconds(1));
			return null;
		}).when(entityManager).refresh(employerAccount);

		assertFailure(Reason.ACCOUNT_NOT_AVAILABLE);
	}

	@Test
	@DisplayName("계좌가 다른 회원 연결 행을 참조하면 거절한다")
	void rejectsDifferentMemberLink() {
		ReflectionTestUtils.setField(workerAccount, "memberLinkId", employerLink.getId());

		assertFailure(Reason.ACCOUNT_NOT_AVAILABLE);
	}

	@Test
	@DisplayName("회원 연결과 계좌의 회원 ID가 다르면 거절한다")
	void rejectsDifferentAccountOwner() {
		ReflectionTestUtils.setField(workerAccount, "memberId", EMPLOYER_ID);

		assertFailure(Reason.ACCOUNT_NOT_AVAILABLE);
	}

	@ParameterizedTest
	@ValueSource(strings = {"ACCOUNT", "GRANT"})
	@DisplayName("출금·수령 계좌 또는 동의가 동일하면 거절한다")
	void rejectsSameAccountOrGrant(String field) {
		workerAccount = account(WORKER_ID, workerLink.getId(), Purpose.SALARY_RECEIVE,
			"ACCOUNT".equals(field) ? EMPLOYER_ACCOUNT : WORKER_ACCOUNT,
			"GRANT".equals(field) ? EMPLOYER_GRANT : WORKER_GRANT, null);

		when(accountLinks.findLockedByMemberIdAndPurpose(WORKER_ID, Purpose.SALARY_RECEIVE)).thenReturn(
			Optional.of(workerAccount));

		assertFailure(Reason.ACCOUNT_NOT_AVAILABLE);
	}

	@ParameterizedTest
	@ValueSource(strings = {"MEMBER_LINK", "ACCOUNT_LINK"})
	@DisplayName("회원 연결이나 급여 계좌 설정이 없으면 거절한다")
	void rejectsMissingConnection(String missing) {
		if ("MEMBER_LINK".equals(missing)) {
			when(memberLinks.findLockedByMemberId(WORKER_ID)).thenReturn(Optional.empty());
		} else {
			when(accountLinks.findLockedByMemberIdAndPurpose(WORKER_ID, Purpose.SALARY_RECEIVE)).thenReturn(
				Optional.empty());
		}

		assertFailure(Reason.ACCOUNT_NOT_AVAILABLE);
	}

	@Test
	@DisplayName("회원이 없으면 지급 대상 회원 오류로 거절한다")
	void rejectsMissingMember() {
		when(members.findByIdForSalaryAccountUpdate(WORKER_ID)).thenReturn(Optional.empty());

		assertFailure(Reason.MEMBER_NOT_ELIGIBLE);
	}

	@ParameterizedTest
	@CsvSource({"0, 5", "10, 0", "5, 5"})
	@DisplayName("잘못된 회원 ID 또는 동일 회원 간 지급을 조회 전에 거절한다")
	void rejectsInvalidMembers(long employerId, long workerId) {
		assertThatThrownBy(() -> reader.read(employerId, workerId)).isInstanceOfSatisfying(SalaryPaymentException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.MEMBER_NOT_ELIGIBLE));

		verifyNoInteractions(members);
		verifyNoInteractions(memberLinks);
		verifyNoInteractions(accountLinks);
	}

	@Test
	@DisplayName("복구용 조회는 유효한 현재 계좌와 동의를 반환한다")
	void findsAvailableAccounts() {
		assertThat(reader.findAvailable(EMPLOYER_ID, WORKER_ID)).contains(
			new SalaryPaymentAccounts(EMPLOYER_ACCOUNT, WORKER_ACCOUNT, EMPLOYER_GRANT, WORKER_GRANT));
	}

	@ParameterizedTest
	@ValueSource(strings = {"UNLINK", "EXPIRE", "MISSING_LINK", "MISSING_ACCOUNT", "WRONG_ROLE"})
	@DisplayName("복구용 조회의 계좌 해제·만료·미설정·회원 부적격은 예외 대신 빈 결과로 반환한다")
	void returnsEmptyWhenAccountsAreUnavailable(String unavailable) {
		switch (unavailable) {
			case "UNLINK" -> workerAccount.unlink(NOW_UTC);
			case "EXPIRE" -> ReflectionTestUtils.setField(workerAccount, "expiresAt", NOW_UTC);
			case "MISSING_LINK" -> when(memberLinks.findLockedByMemberId(WORKER_ID)).thenReturn(Optional.empty());
			case "MISSING_ACCOUNT" -> when(accountLinks.findLockedByMemberIdAndPurpose(WORKER_ID,
				Purpose.SALARY_RECEIVE)).thenReturn(Optional.empty());
			case "WRONG_ROLE" -> ReflectionTestUtils.setField(worker, "role", "EMPLOYER");
			default -> throw new IllegalArgumentException("알 수 없는 테스트 조건");
		}

		assertThat(reader.findAvailable(EMPLOYER_ID, WORKER_ID)).isEmpty();
	}

	@Test
	@DisplayName("복구용 조회의 DB 잠금 오류는 계좌 미설정으로 숨기지 않고 전달한다")
	void propagatesDatabaseFailureFromAvailableLookup() {
		org.springframework.dao.CannotAcquireLockException failure =
			new org.springframework.dao.CannotAcquireLockException("테스트 잠금 오류");
		when(members.findByIdForSalaryAccountUpdate(WORKER_ID)).thenThrow(failure);

		assertThatThrownBy(() -> reader.findAvailable(EMPLOYER_ID, WORKER_ID)).isSameAs(failure);
	}

	private void configure(long employerId, long workerId) {
		employer = member(employerId, MemberRole.EMPLOYER);
		worker = member(workerId, MemberRole.WORKER);

		employerLink = memberLink(employerId, EMPLOYER_ACCOUNT);
		workerLink = memberLink(workerId, WORKER_ACCOUNT);

		employerAccount = account(employerId, employerLink.getId(), Purpose.SALARY_PAYMENT, EMPLOYER_ACCOUNT,
			EMPLOYER_GRANT, null);

		workerAccount = account(workerId, workerLink.getId(), Purpose.SALARY_RECEIVE, WORKER_ACCOUNT, WORKER_GRANT,
			null);

		when(members.findByIdForSalaryAccountUpdate(employerId)).thenReturn(Optional.of(employer));
		when(members.findByIdForSalaryAccountUpdate(workerId)).thenReturn(Optional.of(worker));

		when(memberLinks.findLockedByMemberId(employerId)).thenReturn(Optional.of(employerLink));
		when(memberLinks.findLockedByMemberId(workerId)).thenReturn(Optional.of(workerLink));

		when(accountLinks.findLockedByMemberIdAndPurpose(employerId, Purpose.SALARY_PAYMENT)).thenReturn(
			Optional.of(employerAccount));

		when(accountLinks.findLockedByMemberIdAndPurpose(workerId, Purpose.SALARY_RECEIVE)).thenReturn(
			Optional.of(workerAccount));
	}

	private static Member member(long id, MemberRole role) {
		Member member = new Member("salary-reader-" + id, "unused-test-password", "급여 계좌 테스트", "01000000000", role);

		ReflectionTestUtils.setField(member, "id", id);
		return member;
	}

	private static WonbankMemberLink memberLink(long memberId, String accountRef) {
		WonbankMemberLink link = WonbankMemberLink.create(memberId,
			new WonbankOneWonConfirmResponse(VERIFICATION_REF, "VERIFIED", memberId + 1000L, accountRef,
				NOW_UTC.minusMinutes(10).atOffset(ZoneOffset.UTC)));

		ReflectionTestUtils.setField(link, "id", memberId + 100L);
		return link;
	}

	private static WonbankAccountLink account(long memberId, long memberLinkId, Purpose purpose, String accountRef,
		String grantRef, @Nullable LocalDateTime expiresAt) {
		return WonbankAccountLink.create(memberId, memberLinkId, purpose, accountRef, grantRef, "v1", expiresAt,
			NOW_UTC.minusMinutes(5), NOW_UTC.minusMinutes(5));
	}

	private void assertFailure(Reason expected) {
		assertThatThrownBy(() -> reader.read(EMPLOYER_ID, WORKER_ID)).isInstanceOfSatisfying(
			SalaryPaymentException.class, exception -> assertThat(exception.getReason()).isEqualTo(expected));
	}
}
