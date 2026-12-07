package com.wonday.farm.banking.memberlink.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;

/* kwp6zgnrsh */
@DisplayName("농업 원뱅킹 회원 연결 엔티티 단위 테스트")
class WonbankMemberLinkTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 3, 0);

	private static final String VERIFICATION = "11111111-1111-4111-8111-111111111111";

	private static final String FIRST_ACCOUNT = "22222222-2222-4222-8222-222222222222";

	private static final String SECOND_ACCOUNT = "33333333-3333-4333-8333-333333333333";

	@Test
	@DisplayName("인증 완료 결과로 농업 회원과 원뱅킹 연결을 저장한다")
	void createsMemberLink() {
		WonbankMemberLink link = WonbankMemberLink.create(42L, response(7L, FIRST_ACCOUNT, NOW));

		assertThat(link.getMemberId()).isEqualTo(42L);
		assertThat(link.getWonbankLinkId()).isEqualTo(7L);
		assertThat(link.getVerifiedAccountRef()).isEqualTo(FIRST_ACCOUNT);
		assertThat(link.getLinkedAt()).isEqualTo(NOW);
		assertThat(link.getLastVerifiedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("새 인증은 최근 인증 계좌를 변경하지만 최초 연결 시각은 유지한다")
	void updatesLatestVerifiedAccount() {
		WonbankMemberLink link = WonbankMemberLink.create(42L, response(7L, FIRST_ACCOUNT, NOW));

		link.recordReverified(response(7L, SECOND_ACCOUNT, NOW.plusMinutes(1)));

		assertThat(link.getVerifiedAccountRef()).isEqualTo(SECOND_ACCOUNT);
		assertThat(link.getLinkedAt()).isEqualTo(NOW);
		assertThat(link.getLastVerifiedAt()).isEqualTo(NOW.plusMinutes(1));
	}

	@Test
	@DisplayName("늦게 도착한 과거 인증은 최신 인증 계좌를 덮어쓰지 않는다")
	void ignoresOlderVerification() {
		WonbankMemberLink link = WonbankMemberLink.create(42L, response(7L, SECOND_ACCOUNT, NOW.plusMinutes(1)));

		link.recordReverified(response(7L, FIRST_ACCOUNT, NOW));

		assertThat(link.getVerifiedAccountRef()).isEqualTo(SECOND_ACCOUNT);
		assertThat(link.getLastVerifiedAt()).isEqualTo(NOW.plusMinutes(1));
	}

	@Test
	@DisplayName("같은 완료 결과를 다시 반영해도 연결 정보는 유지한다")
	void preservesSameVerificationOnReplay() {
		WonbankOneWonConfirmResponse response = response(7L, FIRST_ACCOUNT, NOW);

		WonbankMemberLink link = WonbankMemberLink.create(42L, response);

		link.recordReverified(response);

		assertThat(link.getVerifiedAccountRef()).isEqualTo(FIRST_ACCOUNT);
		assertThat(link.getLinkedAt()).isEqualTo(NOW);
		assertThat(link.getLastVerifiedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("다른 원뱅킹 회원 연결 ID로 기존 연결을 조용히 교체하지 않는다")
	void rejectsDifferentMemberLink() {
		WonbankMemberLink link = WonbankMemberLink.create(42L, response(7L, FIRST_ACCOUNT, NOW));

		assertThatThrownBy(() -> link.recordReverified(response(8L, SECOND_ACCOUNT, NOW.plusMinutes(1)))).isInstanceOf(
			IllegalStateException.class);

		assertThat(link.getWonbankLinkId()).isEqualTo(7L);
		assertThat(link.getVerifiedAccountRef()).isEqualTo(FIRST_ACCOUNT);
	}

	private WonbankOneWonConfirmResponse response(long linkId, String accountRef, LocalDateTime verifiedAt) {
		return new WonbankOneWonConfirmResponse(VERIFICATION, "VERIFIED", linkId, accountRef,
			verifiedAt.atOffset(ZoneOffset.UTC));
	}
}