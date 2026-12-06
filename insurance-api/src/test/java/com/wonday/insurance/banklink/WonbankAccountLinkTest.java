package com.wonday.insurance.banklink;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;

/* kwp6zgnrsh */
@DisplayName("원뱅킹 계좌 연결 Entity 단위 테스트")
class WonbankAccountLinkTest {

	private static final long MEMBER_ID = 42L;
	private static final long MEMBER_LINK_ID = 7L;

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String OTHER_ACCOUNT_REF = "44444444-4444-4444-8444-444444444444";

	private static final String OTHER_GRANT_REF = "55555555-5555-4555-8555-555555555555";

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 0, 0, 0, 123_456_000);

	private static final LocalDateTime VERIFIED = NOW.minusSeconds(1);

	@ParameterizedTest
	@EnumSource(Purpose.class)
	@DisplayName("용도별 계좌 연결을 생성한다")
	void connectsAccount(Purpose purpose) {
		WonbankAccountLink link = connect(purpose);

		assertThat(link.getMemberId()).isEqualTo(MEMBER_ID);
		assertThat(link.getMemberLinkId()).isEqualTo(MEMBER_LINK_ID);
		assertThat(link.getPurpose()).isEqualTo(purpose);
		assertThat(link.getAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(link.getGrantRef()).isEqualTo(GRANT_REF);
		assertThat(link.getConsentVersion()).isEqualTo("v1");
		assertThat(link.getExpiresAt()).isNull();
		assertThat(link.getLinkedAt()).isEqualTo(NOW);
		assertThat(link.getVerifiedAt()).isEqualTo(VERIFIED);
		assertThat(link.getUnlinkedAt()).isNull();
		assertThat(link.getVersion()).isZero();
		assertThat(link.isConfigured()).isTrue();
	}

	@Test
	@DisplayName("같은 계좌와 동의를 다시 검증하면 최초 연결 시각을 유지한다")
	void preservesLinkedTimeForSameSetting() {
		WonbankAccountLink link = connect(Purpose.PREMIUM_PAYMENT);

		LocalDateTime nextVerified = NOW.plusMinutes(1);
		LocalDateTime nextNow = nextVerified.plusSeconds(1);

		link.reconnect(ACCOUNT_REF, GRANT_REF, "v1", null, nextVerified, nextNow);

		assertThat(link.getLinkedAt()).isEqualTo(NOW);
		assertThat(link.getVerifiedAt()).isEqualTo(nextVerified);
		assertThat(link.isConfigured()).isTrue();
	}

	@Test
	@DisplayName("계좌를 변경하면 계좌·동의와 연결 시각을 교체한다")
	void replacesAccount() {
		WonbankAccountLink link = connect(Purpose.PREMIUM_PAYMENT);

		LocalDateTime nextVerified = NOW.plusMinutes(1);
		LocalDateTime nextNow = nextVerified.plusSeconds(1);

		link.reconnect(OTHER_ACCOUNT_REF, OTHER_GRANT_REF, "v1", null, nextVerified, nextNow);

		assertThat(link.getAccountRef()).isEqualTo(OTHER_ACCOUNT_REF);
		assertThat(link.getGrantRef()).isEqualTo(OTHER_GRANT_REF);
		assertThat(link.getLinkedAt()).isEqualTo(nextNow);
		assertThat(link.getVerifiedAt()).isEqualTo(nextVerified);
		assertThat(link.getMemberId()).isEqualTo(MEMBER_ID);
		assertThat(link.getMemberLinkId()).isEqualTo(MEMBER_LINK_ID);
		assertThat(link.getPurpose()).isEqualTo(Purpose.PREMIUM_PAYMENT);
	}

	@Test
	@DisplayName("같은 계좌에서 동의만 교체해도 연결 시각을 갱신한다")
	void replacesGrantForSameAccount() {
		WonbankAccountLink link = connect(Purpose.PAYOUT_RECEIVE);

		LocalDateTime nextVerified = NOW.plusMinutes(1);
		LocalDateTime nextNow = nextVerified.plusSeconds(1);

		link.reconnect(ACCOUNT_REF, OTHER_GRANT_REF, "v1", null, nextVerified, nextNow);

		assertThat(link.getAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(link.getGrantRef()).isEqualTo(OTHER_GRANT_REF);
		assertThat(link.getLinkedAt()).isEqualTo(nextNow);
	}

	@Test
	@DisplayName("해제하면 참조값은 보존하고 해제 상태로 바뀐다")
	void unlinksAccount() {
		WonbankAccountLink link = connect(Purpose.PAYOUT_RECEIVE);
		LocalDateTime unlinkedAt = NOW.plusMinutes(1);

		link.unlink(unlinkedAt);

		assertThat(link.isConfigured()).isFalse();
		assertThat(link.getUnlinkedAt()).isEqualTo(unlinkedAt);
		assertThat(link.getAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(link.getGrantRef()).isEqualTo(GRANT_REF);
	}

	@Test
	@DisplayName("해제를 반복해도 최초 해제 시각을 유지한다")
	void preservesFirstUnlinkedTime() {
		WonbankAccountLink link = connect(Purpose.PAYOUT_RECEIVE);
		LocalDateTime first = NOW.plusMinutes(1);

		link.unlink(first);
		link.unlink(first.plusMinutes(1));

		assertThat(link.getUnlinkedAt()).isEqualTo(first);
	}

	@Test
	@DisplayName("시계가 뒤로 조정돼도 연결 시각보다 앞서 해제하지 않는다")
	void boundsUnlinkedTime() {
		WonbankAccountLink link = connect(Purpose.PAYOUT_RECEIVE);

		link.unlink(NOW.minusSeconds(1));

		assertThat(link.getUnlinkedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("해제 후 같은 계좌를 재연결하면 새 연결 시각을 기록한다")
	void reconnectsAfterUnlink() {
		WonbankAccountLink link = connect(Purpose.PAYOUT_RECEIVE);

		link.unlink(NOW.plusMinutes(1));

		LocalDateTime nextVerified = NOW.plusMinutes(2);
		LocalDateTime nextNow = nextVerified.plusSeconds(1);

		link.reconnect(ACCOUNT_REF, GRANT_REF, "v1", null, nextVerified, nextNow);

		assertThat(link.isConfigured()).isTrue();
		assertThat(link.getUnlinkedAt()).isNull();
		assertThat(link.getLinkedAt()).isEqualTo(nextNow);
	}

	@Test
	@DisplayName("이전 검증 결과는 현재 설정을 변경하지 못한다")
	void rejectsOlderVerificationWithoutChangingState() {
		WonbankAccountLink link = connect(Purpose.PREMIUM_PAYMENT);

		assertThatThrownBy(
			() -> link.reconnect(OTHER_ACCOUNT_REF, OTHER_GRANT_REF, "v1", null, VERIFIED.minusSeconds(1),
				NOW.plusMinutes(1))).isInstanceOf(IllegalArgumentException.class);

		assertThat(link.getAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(link.getGrantRef()).isEqualTo(GRANT_REF);
		assertThat(link.getLinkedAt()).isEqualTo(NOW);
		assertThat(link.getVerifiedAt()).isEqualTo(VERIFIED);
	}

	@ParameterizedTest
	@MethodSource("expiredTimes")
	@DisplayName("검증 시각 또는 저장 시각에 만료된 동의는 거절한다")
	void rejectsExpiredGrant(LocalDateTime expiresAt) {
		assertThatThrownBy(
			() -> WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, GRANT_REF,
				"v1", expiresAt, VERIFIED, NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	static Stream<Arguments> expiredTimes() {
		return Stream.of(Arguments.of(VERIFIED.minusSeconds(1)), Arguments.of(VERIFIED),
			Arguments.of(NOW.minusNanos(1_000)), Arguments.of(NOW));
	}

	@Test
	@DisplayName("유효한 만료 시각을 보관한다")
	void storesExpiration() {
		LocalDateTime expiresAt = NOW.plusDays(1);

		WonbankAccountLink link = WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, Purpose.PAYOUT_RECEIVE,
			ACCOUNT_REF, GRANT_REF, "v1", expiresAt, VERIFIED, NOW);

		assertThat(link.getExpiresAt()).isEqualTo(expiresAt);
	}

	@Test
	@DisplayName("마이크로초보다 작은 시각 정밀도는 절삭한다")
	void truncatesTimePrecision() {
		WonbankAccountLink link = WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, Purpose.PAYOUT_RECEIVE,
			ACCOUNT_REF, GRANT_REF, "v1", NOW.plusDays(1).plusNanos(789), VERIFIED.plusNanos(789), NOW.plusNanos(789));

		assertThat(link.getLinkedAt()).isEqualTo(NOW);
		assertThat(link.getVerifiedAt()).isEqualTo(VERIFIED);
		assertThat(link.getExpiresAt()).isEqualTo(NOW.plusDays(1));
	}

	@ParameterizedTest
	@MethodSource("invalidReferences")
	@DisplayName("잘못된 계좌 또는 동의 UUID는 거절한다")
	void rejectsInvalidReferences(String accountRef, String grantRef) {
		assertThatThrownBy(
			() -> WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, Purpose.PREMIUM_PAYMENT, accountRef, grantRef,
				"v1", null, VERIFIED, NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	static Stream<Arguments> invalidReferences() {
		return Stream.of(Arguments.of("invalid", GRANT_REF), Arguments.of(ACCOUNT_REF, "invalid"),
			Arguments.of("1-1-1-1-1", GRANT_REF), Arguments.of(null, GRANT_REF), Arguments.of(ACCOUNT_REF, null));
	}

	@ParameterizedTest
	@MethodSource("invalidOwners")
	@DisplayName("회원과 회원 연결 ID는 양수여야 한다")
	void rejectsInvalidOwners(long memberId, long memberLinkId) {
		assertThatThrownBy(
			() -> WonbankAccountLink.connect(memberId, memberLinkId, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, GRANT_REF,
				"v1", null, VERIFIED, NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	static Stream<Arguments> invalidOwners() {
		return Stream.of(Arguments.of(0L, MEMBER_LINK_ID), Arguments.of(-1L, MEMBER_LINK_ID),
			Arguments.of(MEMBER_ID, 0L), Arguments.of(MEMBER_ID, -1L));
	}

	@Test
	@DisplayName("지원하지 않는 동의 버전은 거절한다")
	void rejectsUnsupportedVersion() {
		assertThatThrownBy(
			() -> WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, GRANT_REF,
				"v2", null, VERIFIED, NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("문자열 표현에 계좌와 동의 참조값을 남기지 않는다")
	void redactsReferences() {
		WonbankAccountLink link = connect(Purpose.PREMIUM_PAYMENT);

		assertThat(link.toString()).isEqualTo("WonbankAccountLink[REDACTED]");
	}

	private WonbankAccountLink connect(Purpose purpose) {
		return WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, purpose, ACCOUNT_REF, GRANT_REF, "v1", null,
			VERIFIED, NOW);
	}
}