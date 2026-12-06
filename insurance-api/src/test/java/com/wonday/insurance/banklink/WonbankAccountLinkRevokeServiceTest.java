package com.wonday.insurance.banklink;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 계좌 연결 해제 서비스 단위 테스트")
class WonbankAccountLinkRevokeServiceTest {

	private static final long MEMBER_ID = 42L;

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 0, 0);

	private static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

	@Mock
	private MemberAccessService members;

	@Mock
	private WonbankAccountLinkRepository accountLinks;

	@Mock
	private EntityManager entityManager;

	private WonbankAccountLinkRevokeService service;

	@BeforeEach
	void setUp() {
		service = new WonbankAccountLinkRevokeService(members, accountLinks, entityManager, CLOCK);
	}

	@Test
	@DisplayName("회원과 계좌 설정을 잠근 뒤 해제 시각을 저장한다")
	void revokesSetting() {
		WonbankAccountLink existing = setting();
		givenExisting(existing);

		service.revoke(MEMBER_ID, Purpose.PREMIUM_PAYMENT);

		assertThat(existing.isConfigured()).isFalse();
		assertThat(existing.getUnlinkedAt()).isEqualTo(NOW);
		assertThat(existing.getAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(existing.getGrantRef()).isEqualTo(GRANT_REF);

		InOrder order = inOrder(members, accountLinks, entityManager);

		order.verify(members).lockWorker(MEMBER_ID);
		order.verify(members).requireWorker(MEMBER_ID);
		order.verify(accountLinks).findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PREMIUM_PAYMENT);
		order.verify(entityManager).refresh(existing, LockModeType.PESSIMISTIC_WRITE);
		order.verify(accountLinks).flush();

		verify(accountLinks, never()).delete(any(WonbankAccountLink.class));
	}

	@Test
	@DisplayName("설정이 없으면 추가 저장 없이 성공한다")
	void acceptsMissingSetting() {
		when(accountLinks.findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PREMIUM_PAYMENT)).thenReturn(
			Optional.empty());

		assertThatCode(() -> service.revoke(MEMBER_ID, Purpose.PREMIUM_PAYMENT)).doesNotThrowAnyException();

		verify(accountLinks, never()).flush();
		verifyNoInteractions(entityManager);
	}

	@Test
	@DisplayName("이미 해제된 설정은 최초 해제 시각을 유지한다")
	void preservesOriginalRevocation() {
		WonbankAccountLink existing = setting();
		LocalDateTime original = NOW.minusHours(1);

		existing.unlink(original);
		givenExisting(existing);

		service.revoke(MEMBER_ID, Purpose.PREMIUM_PAYMENT);

		assertThat(existing.getUnlinkedAt()).isEqualTo(original);
		assertThat(existing.isConfigured()).isFalse();
	}

	@Test
	@DisplayName("잠금 후 다시 읽은 해제 상태를 사용한다")
	void usesRefreshedState() {
		WonbankAccountLink existing = setting();
		givenExisting(existing);

		LocalDateTime previousRevocation = NOW.minusHours(1);

		doAnswer(invocation -> {
			existing.unlink(previousRevocation);
			return null;
		}).when(entityManager).refresh(existing, LockModeType.PESSIMISTIC_WRITE);

		service.revoke(MEMBER_ID, Purpose.PREMIUM_PAYMENT);

		assertThat(existing.getUnlinkedAt()).isEqualTo(previousRevocation);
	}

	@Test
	@DisplayName("잠금 후 현재 근로자 권한이 없으면 설정을 변경하지 않는다")
	void rejectsChangedRole() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.FORBIDDEN);

		doThrow(failure).when(members).requireWorker(MEMBER_ID);

		assertThatThrownBy(() -> service.revoke(MEMBER_ID, Purpose.PREMIUM_PAYMENT)).isSameAs(failure);

		verify(members).lockWorker(MEMBER_ID);
		verifyNoInteractions(accountLinks, entityManager);
	}

	@Test
	@DisplayName("용도가 없으면 잠금과 조회 전에 거절한다")
	void rejectsMissingPurpose() {
		assertThatThrownBy(() -> service.revoke(MEMBER_ID, null)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
				assertThat(exception.getCode()).isEqualTo("INVALID_ACCOUNT_LINK_REQUEST");
			});

		verifyNoInteractions(members, accountLinks, entityManager);
	}

	private void givenExisting(WonbankAccountLink existing) {
		when(accountLinks.findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PREMIUM_PAYMENT)).thenReturn(
			Optional.of(existing));
	}

	private WonbankAccountLink setting() {
		return WonbankAccountLink.connect(MEMBER_ID, 7L, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, GRANT_REF, "v1", null,
			NOW.minusDays(1).minusSeconds(1), NOW.minusDays(1));
	}
}