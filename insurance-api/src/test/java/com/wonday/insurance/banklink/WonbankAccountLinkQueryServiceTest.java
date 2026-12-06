package com.wonday.insurance.banklink;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberAccessService;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 계좌 연결 조회 서비스 단위 테스트")
class WonbankAccountLinkQueryServiceTest {

	private static final long MEMBER_ID = 42L;

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 0, 0);

	@Mock
	private MemberAccessService members;

	@Mock
	private WonbankAccountLinkRepository accountLinks;

	private WonbankAccountLinkQueryService service;

	@BeforeEach
	void setUp() {
		service = new WonbankAccountLinkQueryService(members, accountLinks);
	}

	@Test
	@DisplayName("설정이 없으면 빈 목록을 반환한다")
	void returnsEmptyList() {
		when(accountLinks.findByMemberIdAndUnlinkedAtIsNullOrderByPurposeAsc(MEMBER_ID)).thenReturn(List.of());

		List<WonbankAccountLinkView> result = service.findMyAccounts(MEMBER_ID);

		assertThat(result).isEmpty();

		verify(members).requireWorker(MEMBER_ID);
		verify(accountLinks).findByMemberIdAndUnlinkedAtIsNullOrderByPurposeAsc(MEMBER_ID);
	}

	@Test
	@DisplayName("본인의 용도별 설정을 응답으로 변환한다")
	void returnsOwnedSettings() {
		WonbankAccountLink payout = setting(Purpose.PAYOUT_RECEIVE);
		WonbankAccountLink premium = setting(Purpose.PREMIUM_PAYMENT);

		when(accountLinks.findByMemberIdAndUnlinkedAtIsNullOrderByPurposeAsc(MEMBER_ID)).thenReturn(
			List.of(payout, premium));

		List<WonbankAccountLinkView> result = service.findMyAccounts(MEMBER_ID);

		assertThat(result).extracting(WonbankAccountLinkView::purpose)
			.containsExactly(Purpose.PAYOUT_RECEIVE, Purpose.PREMIUM_PAYMENT);

		assertThat(result).extracting(WonbankAccountLinkView::accountRef).containsOnly(ACCOUNT_REF);

		assertThat(result.getFirst().linkedAt()).isEqualTo(
			NOW.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}

	@Test
	@DisplayName("만료된 설정도 삭제하지 않고 만료 시각과 함께 반환한다")
	void returnsExpiredSetting() {
		LocalDateTime expiration = NOW.minusHours(1);

		WonbankAccountLink expired = WonbankAccountLink.connect(MEMBER_ID, 7L, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF,
			GRANT_REF, "v1", expiration, NOW.minusDays(2), NOW.minusDays(1));

		when(accountLinks.findByMemberIdAndUnlinkedAtIsNullOrderByPurposeAsc(MEMBER_ID)).thenReturn(List.of(expired));

		List<WonbankAccountLinkView> result = service.findMyAccounts(MEMBER_ID);

		assertThat(result).hasSize(1);
		assertThat(result.getFirst().expiresAt()).isEqualTo(
			expiration.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));

		verify(accountLinks, never()).delete(any(WonbankAccountLink.class));
	}

	@Test
	@DisplayName("근로자 권한이 없으면 계좌 설정을 조회하지 않는다")
	void rejectsUnauthorizedMember() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.FORBIDDEN);

		doThrow(failure).when(members).requireWorker(MEMBER_ID);

		assertThatThrownBy(() -> service.findMyAccounts(MEMBER_ID)).isSameAs(failure);

		verifyNoInteractions(accountLinks);
	}

	private WonbankAccountLink setting(Purpose purpose) {
		return WonbankAccountLink.connect(MEMBER_ID, 7L, purpose, ACCOUNT_REF, GRANT_REF, "v1", null,
			NOW.minusSeconds(1), NOW);
	}
}