package com.wonday.insurance.banklink;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.insurance.banking.WonbankMemberLinkResponse;

/* kwp6zgnrsh */
@DisplayName("보험 회원의 원뱅킹 연결 엔티티 단위 테스트")
class WonbankMemberLinkTest {

	private static final long MEMBER_ID = 123L;
	private static final long REMOTE_LINK_ID = 7L;

	private static final String CUSTOMER_REF = "11111111-2222-4333-8444-555555555555";

	private static final String OTHER_CUSTOMER_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final LocalDateTime FIRST_CONFIRMED_AT = LocalDateTime.of(2026, 12, 5, 0, 0);

	@Test
	@DisplayName("정상 응답으로 최초 연결 정보와 확인 시각을 저장한다")
	void createsConfirmedLink() {
		WonbankMemberLink link = WonbankMemberLink.confirmed(MEMBER_ID, response(), FIRST_CONFIRMED_AT);

		assertThat(link.getId()).isNull();
		assertThat(link.getMemberId()).isEqualTo(MEMBER_ID);
		assertThat(link.getWonbankLinkId()).isEqualTo(REMOTE_LINK_ID);
		assertThat(link.getWonbankCustomerRef()).isEqualTo(CUSTOMER_REF);
		assertThat(link.getLinkedAt()).isEqualTo(FIRST_CONFIRMED_AT);
		assertThat(link.getLastVerifiedAt()).isEqualTo(FIRST_CONFIRMED_AT);
	}

	@Test
	@DisplayName("같은 연결을 다시 확인하면 최초 연결 시각은 유지한다")
	void updatesOnlyLastVerificationTime() {
		WonbankMemberLink link = confirmed();

		LocalDateTime verifiedAt = FIRST_CONFIRMED_AT.plusHours(1);

		link.confirmAgain(response(), verifiedAt);

		assertThat(link.getLinkedAt()).isEqualTo(FIRST_CONFIRMED_AT);
		assertThat(link.getLastVerifiedAt()).isEqualTo(verifiedAt);
		assertThat(link.getWonbankLinkId()).isEqualTo(REMOTE_LINK_ID);
		assertThat(link.getWonbankCustomerRef()).isEqualTo(CUSTOMER_REF);
	}

	@Test
	@DisplayName("다른 원뱅킹 연결 ID로 기존 연결을 덮어쓰지 않는다")
	void rejectsDifferentRemoteLinkId() {
		WonbankMemberLink link = confirmed();

		WonbankMemberLinkResponse different = new WonbankMemberLinkResponse(8L, CUSTOMER_REF, "INSURANCE",
			Long.toString(MEMBER_ID));

		assertThatThrownBy(() -> link.confirmAgain(different, FIRST_CONFIRMED_AT.plusHours(1))).isInstanceOf(
			IllegalStateException.class);

		assertOriginalConnection(link);
	}

	@Test
	@DisplayName("다른 고객 참조값으로 기존 연결을 덮어쓰지 않는다")
	void rejectsDifferentCustomerReference() {
		WonbankMemberLink link = confirmed();

		WonbankMemberLinkResponse different = new WonbankMemberLinkResponse(REMOTE_LINK_ID, OTHER_CUSTOMER_REF,
			"INSURANCE", Long.toString(MEMBER_ID));

		assertThatThrownBy(() -> link.confirmAgain(different, FIRST_CONFIRMED_AT.plusHours(1))).isInstanceOf(
			IllegalStateException.class);

		assertOriginalConnection(link);
	}

	@Test
	@DisplayName("다른 보험 회원의 응답으로 최초 연결을 생성하지 않는다")
	void rejectsDifferentOwnerOnCreation() {
		WonbankMemberLinkResponse differentOwner = new WonbankMemberLinkResponse(REMOTE_LINK_ID, CUSTOMER_REF,
			"INSURANCE", "456");

		assertThatThrownBy(
			() -> WonbankMemberLink.confirmed(MEMBER_ID, differentOwner, FIRST_CONFIRMED_AT)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("재확인에서도 다른 보험 회원의 응답을 거절한다")
	void rejectsDifferentOwnerOnVerification() {
		WonbankMemberLink link = confirmed();

		WonbankMemberLinkResponse differentOwner = new WonbankMemberLinkResponse(REMOTE_LINK_ID, CUSTOMER_REF,
			"INSURANCE", "456");

		assertThatThrownBy(() -> link.confirmAgain(differentOwner, FIRST_CONFIRMED_AT.plusHours(1))).isInstanceOf(
			IllegalArgumentException.class);

		assertOriginalConnection(link);
	}

	@ParameterizedTest(name = "회원 ID={0}")
	@ValueSource(longs = {0L, -1L})
	@DisplayName("유효하지 않은 보험 회원 ID로 연결을 생성하지 않는다")
	void rejectsInvalidMemberId(long memberId) {
		assertThatThrownBy(() -> WonbankMemberLink.confirmed(memberId, response(), FIRST_CONFIRMED_AT)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("응답이나 확인 시각이 없으면 연결을 생성하지 않는다")
	void rejectsMissingCreationInput() {
		assertThatThrownBy(() -> WonbankMemberLink.confirmed(MEMBER_ID, null, FIRST_CONFIRMED_AT)).isInstanceOf(
			NullPointerException.class);

		assertThatThrownBy(() -> WonbankMemberLink.confirmed(MEMBER_ID, response(), null)).isInstanceOf(
			NullPointerException.class);
	}

	@Test
	@DisplayName("재확인 입력이 없으면 기존 연결을 변경하지 않는다")
	void rejectsMissingVerificationInput() {
		WonbankMemberLink link = confirmed();

		assertThatThrownBy(() -> link.confirmAgain(null, FIRST_CONFIRMED_AT.plusHours(1))).isInstanceOf(
			NullPointerException.class);

		assertThatThrownBy(() -> link.confirmAgain(response(), null)).isInstanceOf(NullPointerException.class);

		assertOriginalConnection(link);
	}

	@Test
	@DisplayName("시계가 뒤로 조정돼도 마지막 확인 시각을 되돌리지 않는다")
	void keepsLatestVerificationTime() {
		WonbankMemberLink link = confirmed();

		LocalDateTime latest = FIRST_CONFIRMED_AT.plusHours(2);

		link.confirmAgain(response(), latest);
		link.confirmAgain(response(), FIRST_CONFIRMED_AT.plusHours(1));
		link.confirmAgain(response(), FIRST_CONFIRMED_AT.minusHours(1));

		assertThat(link.getLinkedAt()).isEqualTo(FIRST_CONFIRMED_AT);
		assertThat(link.getLastVerifiedAt()).isEqualTo(latest);
	}

	@Test
	@DisplayName("DB 저장 정밀도에 맞춰 확인 시각을 마이크로초까지 보관한다")
	void truncatesTimestampToMicroseconds() {
		LocalDateTime withNanos = FIRST_CONFIRMED_AT.withNano(123_456_789);

		WonbankMemberLink link = WonbankMemberLink.confirmed(MEMBER_ID, response(), withNanos);

		LocalDateTime expected = FIRST_CONFIRMED_AT.withNano(123_456_000);

		assertThat(link.getLinkedAt()).isEqualTo(expected);
		assertThat(link.getLastVerifiedAt()).isEqualTo(expected);

		link.confirmAgain(response(), withNanos.plusSeconds(1));

		assertThat(link.getLastVerifiedAt()).isEqualTo(expected.plusSeconds(1));
	}

	private WonbankMemberLink confirmed() {
		return WonbankMemberLink.confirmed(MEMBER_ID, response(), FIRST_CONFIRMED_AT);
	}

	private WonbankMemberLinkResponse response() {
		return new WonbankMemberLinkResponse(REMOTE_LINK_ID, CUSTOMER_REF, "INSURANCE", Long.toString(MEMBER_ID));
	}

	private void assertOriginalConnection(WonbankMemberLink link) {
		assertThat(link.getMemberId()).isEqualTo(MEMBER_ID);
		assertThat(link.getWonbankLinkId()).isEqualTo(REMOTE_LINK_ID);
		assertThat(link.getWonbankCustomerRef()).isEqualTo(CUSTOMER_REF);
		assertThat(link.getLinkedAt()).isEqualTo(FIRST_CONFIRMED_AT);
		assertThat(link.getLastVerifiedAt()).isEqualTo(FIRST_CONFIRMED_AT);
	}
}