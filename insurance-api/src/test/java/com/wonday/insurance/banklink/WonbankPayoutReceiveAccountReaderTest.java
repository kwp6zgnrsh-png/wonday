package com.wonday.insurance.banklink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberRole;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("보험금 수령 계좌 Reader 단위 테스트")
class WonbankPayoutReceiveAccountReaderTest {

	private static final long MEMBER_ID = 42L;

	private static final long MEMBER_LINK_ID = 7L;

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 3, 0);

	private static final String ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String GRANT = "22222222-2222-4222-8222-222222222222";

	@Mock
	private WonbankMemberLinkRepository memberLinks;

	@Mock
	private WonbankAccountLinkRepository accountLinks;

	@Mock
	private EntityManager entityManager;

	@Mock
	private TypedQuery<Object> memberLockQuery;

	@Mock
	private TypedQuery<MemberRole> memberRoleQuery;

	private WonbankPayoutReceiveAccountReader reader;

	@BeforeEach
	void setUp() {
		reader = readerAt(NOW);
	}

	@Test
	@DisplayName("유효한 보험금 수령 계좌와 동의를 반환한다")
	void returnsConfiguredAccount() {
		stubMember(MemberRole.WORKER);

		WonbankMemberLink memberLink = memberLink();
		WonbankAccountLink accountLink = account(null);

		stubLinks(memberLink, accountLink);

		WonbankPayoutReceiveAccount result = reader.readForPayment(MEMBER_ID);

		assertThat(result.memberId()).isEqualTo(MEMBER_ID);
		assertThat(result.accountRef()).isEqualTo(ACCOUNT);
		assertThat(result.grantRef()).isEqualTo(GRANT);

		verify(memberLockQuery).setLockMode(LockModeType.PESSIMISTIC_WRITE);

		verify(entityManager).refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);

		verify(entityManager).refresh(accountLink, LockModeType.PESSIMISTIC_WRITE);
	}

	@Test
	@DisplayName("회원 ID가 유효하지 않으면 조회를 시작하지 않는다")
	void rejectsInvalidMemberId() {
		assertThatThrownBy(() -> reader.readForPayment(0L)).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(entityManager, memberLinks, accountLinks);
	}

	@Test
	@DisplayName("회원이 없으면 연결 정보를 조회하지 않는다")
	void rejectsMissingMember() {
		stubMemberLock(List.of());

		assertError("WONBANK_PAYOUT_MEMBER_INVALID", () -> reader.readForPayment(MEMBER_ID));

		verifyNoInteractions(memberLinks, accountLinks);
	}

	@Test
	@DisplayName("현재 회원 역할이 근로자가 아니면 지급 준비를 거절한다")
	void rejectsNonWorker() {
		stubMember(MemberRole.ADMIN);

		assertError("WONBANK_PAYOUT_MEMBER_INVALID", () -> reader.readForPayment(MEMBER_ID));

		verifyNoInteractions(memberLinks, accountLinks);
	}

	@Test
	@DisplayName("원뱅킹 회원 연결이 없으면 거절한다")
	void rejectsMissingMemberLink() {
		stubMember(MemberRole.WORKER);

		when(memberLinks.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.empty());

		assertError("WONBANK_MEMBER_LINK_REQUIRED", () -> reader.readForPayment(MEMBER_ID));

		verifyNoInteractions(accountLinks);
	}

	@Test
	@DisplayName("보험금 수령 계좌가 없으면 거절한다")
	void rejectsMissingAccount() {
		stubMember(MemberRole.WORKER);

		WonbankMemberLink memberLink = memberLink();

		when(memberLinks.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.of(memberLink));

		when(accountLinks.findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PAYOUT_RECEIVE)).thenReturn(
			Optional.empty());

		assertError("WONBANK_PAYOUT_ACCOUNT_REQUIRED", () -> reader.readForPayment(MEMBER_ID));

		verify(entityManager).refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);
	}

	@Test
	@DisplayName("잠금 후 다시 읽은 계좌가 해제 상태면 거절한다")
	void rejectsAccountUnlinkedDuringRefresh() {
		stubMember(MemberRole.WORKER);

		WonbankMemberLink memberLink = memberLink();
		WonbankAccountLink accountLink = account(null);

		stubLinks(memberLink, accountLink);

		// 먼저 실행되는 회원 연결 재조회도 명시적으로 설정한다.
		doNothing().when(entityManager).refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);

		// 계좌 연결 재조회 시 DB에서 해제 상태를 읽은 상황을 재현한다.
		doAnswer(invocation -> {
			accountLink.unlink(NOW);
			return null;
		}).when(entityManager).refresh(accountLink, LockModeType.PESSIMISTIC_WRITE);

		assertError("WONBANK_PAYOUT_ACCOUNT_REQUIRED", () -> reader.readForPayment(MEMBER_ID));

		assertThat(accountLink.getUnlinkedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("동의 만료 직전에는 수령 계좌를 사용할 수 있다")
	void acceptsBeforeExpiration() {
		stubMember(MemberRole.WORKER);

		WonbankMemberLink memberLink = memberLink();
		WonbankAccountLink accountLink = account(NOW.plusSeconds(1));

		stubLinks(memberLink, accountLink);

		WonbankPayoutReceiveAccount result = reader.readForPayment(MEMBER_ID);

		assertThat(result.accountRef()).isEqualTo(ACCOUNT);
		assertThat(result.grantRef()).isEqualTo(GRANT);
	}

	@Test
	@DisplayName("동의 만료 시각과 같으면 지급 준비를 거절한다")
	void rejectsAtExpiration() {
		stubMember(MemberRole.WORKER);

		WonbankMemberLink memberLink = memberLink();
		WonbankAccountLink accountLink = account(NOW.plusSeconds(1));

		stubLinks(memberLink, accountLink);

		WonbankPayoutReceiveAccountReader expiredReader = readerAt(NOW.plusSeconds(1));

		assertError("WONBANK_PAYOUT_GRANT_EXPIRED", () -> expiredReader.readForPayment(MEMBER_ID));
	}

	@Test
	@DisplayName("계좌의 회원 연결 ID가 다르면 지급 준비를 거절한다")
	void rejectsDifferentMemberLink() {
		stubMember(MemberRole.WORKER);

		WonbankMemberLink memberLink = memberLink();
		WonbankAccountLink accountLink = account(null);

		ReflectionTestUtils.setField(accountLink, "memberLinkId", MEMBER_LINK_ID + 1L);

		stubLinks(memberLink, accountLink);

		assertError("WONBANK_PAYOUT_ACCOUNT_INVALID", () -> reader.readForPayment(MEMBER_ID));
	}

	private WonbankPayoutReceiveAccountReader readerAt(LocalDateTime nowUtc) {
		Clock clock = Clock.fixed(nowUtc.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

		return new WonbankPayoutReceiveAccountReader(memberLinks, accountLinks, entityManager, clock);
	}

	private void stubMember(MemberRole role) {
		stubMemberLock(List.of(new Object()));

		when(entityManager.createQuery(anyString(), eq(MemberRole.class))).thenReturn(memberRoleQuery);

		when(memberRoleQuery.setParameter("memberId", MEMBER_ID)).thenReturn(memberRoleQuery);

		when(memberRoleQuery.getResultList()).thenReturn(List.of(role));
	}

	private void stubMemberLock(List<Object> members) {
		when(entityManager.createQuery(anyString(), eq(Object.class))).thenReturn(memberLockQuery);

		when(memberLockQuery.setParameter("memberId", MEMBER_ID)).thenReturn(memberLockQuery);

		when(memberLockQuery.setLockMode(LockModeType.PESSIMISTIC_WRITE)).thenReturn(memberLockQuery);

		when(memberLockQuery.getResultList()).thenReturn(members);
	}

	private void stubLinks(WonbankMemberLink memberLink, WonbankAccountLink accountLink) {
		when(memberLinks.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.of(memberLink));

		when(accountLinks.findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PAYOUT_RECEIVE)).thenReturn(
			Optional.of(accountLink));
	}

	private WonbankMemberLink memberLink() {
		WonbankMemberLink link = new WonbankMemberLink();

		ReflectionTestUtils.setField(link, "id", MEMBER_LINK_ID);
		ReflectionTestUtils.setField(link, "memberId", MEMBER_ID);

		return link;
	}

	private WonbankAccountLink account(LocalDateTime expiresAt) {
		return WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, Purpose.PAYOUT_RECEIVE, ACCOUNT, GRANT, "v1",
			expiresAt, NOW.minusMinutes(1), NOW.minusMinutes(1));
	}

	private void assertError(String expectedCode, Runnable action) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(WonbankAccountLinkException.class, exception -> {
			assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);

			assertThat(exception.getCode()).isEqualTo(expectedCode);
		});
	}
}