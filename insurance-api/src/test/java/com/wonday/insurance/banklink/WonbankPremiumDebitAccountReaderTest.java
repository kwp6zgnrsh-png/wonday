package com.wonday.insurance.banklink;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankMemberLinkResponse;
import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 출금 계좌 조회 Reader 단위 테스트")
class WonbankPremiumDebitAccountReaderTest {

	private static final long MEMBER_ID = 42L;
	private static final long MEMBER_LINK_ID = 7L;

	private static final String CUSTOMER_REF = "11111111-1111-4111-8111-111111111111";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

	@Mock
	private MemberAccessService members;

	@Mock
	private WonbankMemberLinkRepository memberLinks;

	@Mock
	private WonbankAccountLinkRepository accountLinks;

	@Mock
	private EntityManager entityManager;

	private WonbankPremiumDebitAccountReader reader;

	private WonbankMemberLink memberLink;
	private WonbankAccountLink accountLink;

	@BeforeEach
	void setUp() {
		reader = new WonbankPremiumDebitAccountReader(members, memberLinks, accountLinks, entityManager, CLOCK);

		memberLink = WonbankMemberLink.confirmed(MEMBER_ID,
			new WonbankMemberLinkResponse(9L, CUSTOMER_REF, "INSURANCE", Long.toString(MEMBER_ID)), NOW.minusDays(1));

		ReflectionTestUtils.setField(memberLink, "id", MEMBER_LINK_ID);

		accountLink = WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF,
			GRANT_REF, "v1", null, NOW.minusDays(1), NOW.minusDays(1));
	}

	@Test
	@DisplayName("현재 회원의 보험료 출금 계좌와 동의를 반환한다")
	void readsPremiumDebitAccount() {
		givenMemberLink();
		givenAccountLink();

		WonbankPremiumDebitAccount result = reader.readForPayment(MEMBER_ID);

		assertThat(result).isEqualTo(new WonbankPremiumDebitAccount(MEMBER_ID, ACCOUNT_REF, GRANT_REF));

		InOrder order = inOrder(members, memberLinks, accountLinks, entityManager);

		order.verify(members).lockWorker(MEMBER_ID);
		order.verify(members).requireWorker(MEMBER_ID);
		order.verify(memberLinks).findLockedByMemberId(MEMBER_ID);
		order.verify(entityManager).refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);
		order.verify(accountLinks).findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PREMIUM_PAYMENT);
		order.verify(entityManager).refresh(accountLink, LockModeType.PESSIMISTIC_WRITE);
	}

	@Test
	@DisplayName("회원 연결이 없으면 출금 계좌를 조회하지 않는다")
	void rejectsMissingMemberLink() {
		when(memberLinks.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.empty());

		assertConflict("WONBANK_MEMBER_LINK_REQUIRED");

		verifyNoInteractions(accountLinks);
	}

	@Test
	@DisplayName("보험료 출금 설정이 없으면 연결을 요구한다")
	void rejectsMissingAccount() {
		givenMemberLink();

		when(accountLinks.findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PREMIUM_PAYMENT)).thenReturn(
			Optional.empty());

		assertConflict("WONBANK_PREMIUM_ACCOUNT_REQUIRED");
	}

	@Test
	@DisplayName("해제한 계좌 설정은 사용할 수 없다")
	void rejectsUnlinkedSetting() {
		accountLink.unlink(NOW.minusHours(1));

		givenMemberLink();
		givenAccountLink();

		assertConflict("WONBANK_PREMIUM_ACCOUNT_REQUIRED");
	}

	@Test
	@DisplayName("잠금 후 다시 읽은 설정이 해제 상태면 거절한다")
	void rejectsSettingUnlinkedAfterRefresh() {
		givenMemberLink();
		givenAccountLink();

		// 먼저 실행되는 회원 연결 재조회는 변경 없이 통과시킨다.
		doNothing().when(entityManager).refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);

		// 이후 계좌 설정을 다시 읽으면 해제 상태가 된 상황을 재현한다.
		doAnswer(invocation -> {
			accountLink.unlink(NOW.minusHours(1));
			return null;
		}).when(entityManager).refresh(accountLink, LockModeType.PESSIMISTIC_WRITE);

		assertConflict("WONBANK_PREMIUM_ACCOUNT_REQUIRED");
	}

	@ParameterizedTest
	@ValueSource(longs = {-1L, 0L})
	@DisplayName("만료 시각이 지났거나 현재 시각과 같으면 거절한다")
	void rejectsExpiredGrant(long secondsFromNow) {
		ReflectionTestUtils.setField(accountLink, "expiresAt", NOW.plusSeconds(secondsFromNow));

		givenMemberLink();
		givenAccountLink();

		assertConflict("WONBANK_ACCOUNT_GRANT_EXPIRED");
	}

	@Test
	@DisplayName("아직 만료되지 않은 설정은 반환한다")
	void acceptsUnexpiredGrant() {
		ReflectionTestUtils.setField(accountLink, "expiresAt", NOW.plusSeconds(1));

		givenMemberLink();
		givenAccountLink();

		assertThat(reader.readForPayment(MEMBER_ID).accountRef()).isEqualTo(ACCOUNT_REF);
	}

	@ParameterizedTest
	@MethodSource("invalidSettings")
	@DisplayName("소유자·회원 연결·용도·동의 버전이 다르면 거절한다")
	void rejectsInvalidSetting(String field, Object value) {
		ReflectionTestUtils.setField(accountLink, field, value);

		givenMemberLink();
		givenAccountLink();

		assertConflict("WONBANK_ACCOUNT_SETTING_INVALID");
	}

	static Stream<Arguments> invalidSettings() {
		return Stream.of(Arguments.of("memberId", 99L), Arguments.of("memberLinkId", 99L),
			Arguments.of("purpose", Purpose.PAYOUT_RECEIVE), Arguments.of("consentVersion", "v2"));
	}

	@Test
	@DisplayName("회원 연결 자체의 소유자가 다르면 거절한다")
	void rejectsWrongMemberLinkOwner() {
		ReflectionTestUtils.setField(memberLink, "memberId", 99L);

		givenMemberLink();
		givenAccountLink();

		assertConflict("WONBANK_ACCOUNT_SETTING_INVALID");
	}

	@Test
	@DisplayName("현재 근로자 권한이 없으면 설정을 조회하지 않는다")
	void rejectsChangedRole() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.FORBIDDEN);

		doThrow(failure).when(members).requireWorker(MEMBER_ID);

		assertThatThrownBy(() -> reader.readForPayment(MEMBER_ID)).isSameAs(failure);

		verify(members).lockWorker(MEMBER_ID);
		verifyNoInteractions(memberLinks, accountLinks, entityManager);
	}

	@Test
	@DisplayName("계좌 정보의 문자열 표현에 참조값을 노출하지 않는다")
	void redactsAccountSnapshot() {
		WonbankPremiumDebitAccount snapshot = new WonbankPremiumDebitAccount(MEMBER_ID, ACCOUNT_REF, GRANT_REF);

		assertThat(snapshot.toString()).isEqualTo("WonbankPremiumDebitAccount[REDACTED]");
	}

	private void givenMemberLink() {
		when(memberLinks.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.of(memberLink));
	}

	private void givenAccountLink() {
		when(accountLinks.findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PREMIUM_PAYMENT)).thenReturn(
			Optional.of(accountLink));
	}

	private void assertConflict(String expectedCode) {
		assertThatThrownBy(() -> reader.readForPayment(MEMBER_ID)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
				assertThat(exception.getCode()).isEqualTo(expectedCode);
			});
	}
}