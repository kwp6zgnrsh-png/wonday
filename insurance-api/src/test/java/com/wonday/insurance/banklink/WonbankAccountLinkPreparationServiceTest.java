package com.wonday.insurance.banklink;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationRequest;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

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

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 계좌 연결 준비 서비스 단위 테스트")
class WonbankAccountLinkPreparationServiceTest {

	private static final long MEMBER_ID = 42L;

	private static final String CUSTOMER_REF = "11111111-1111-4111-8111-111111111111";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	@Mock
	private MemberAccessService members;

	@Mock
	private WonbankMemberLinkRepository memberLinks;

	@Mock
	private WonbankAccountLinkRepository accountLinks;

	@Mock
	private EntityManager entityManager;

	@Mock
	private WonbankMemberLink memberLink;

	private WonbankAccountLinkPreparationService service;

	@BeforeEach
	void setUp() {
		service = new WonbankAccountLinkPreparationService(members, memberLinks, accountLinks, entityManager);
	}

	@Test
	@DisplayName("최초 등록은 회원 연결 정보와 버전 없는 준비 정보를 반환한다")
	void preparesInitialConnection() {
		givenMemberLink();

		when(accountLinks.findByMemberIdAndPurpose(MEMBER_ID, Purpose.PREMIUM_PAYMENT)).thenReturn(Optional.empty());

		WonbankAccountLinkPreparation prepared = prepare();

		assertThat(prepared.memberId()).isEqualTo(MEMBER_ID);
		assertThat(prepared.memberLinkId()).isEqualTo(7L);
		assertThat(prepared.wonbankLinkId()).isEqualTo(9L);
		assertThat(prepared.customerRef()).isEqualTo(CUSTOMER_REF);
		assertThat(prepared.expectedVersion()).isNull();

		assertThat(prepared.request()).isEqualTo(
			new WonbankAccountGrantVerificationRequest("42", ACCOUNT_REF, GRANT_REF, Purpose.PREMIUM_PAYMENT));

		verify(members).requireWorker(MEMBER_ID);
		verify(entityManager).refresh(memberLink);
	}

	@Test
	@DisplayName("기존 설정을 다시 읽고 현재 버전을 준비 정보에 담는다")
	void capturesCurrentVersionAfterRefresh() {
		givenMemberLink();

		WonbankAccountLink existing = mock(WonbankAccountLink.class);

		when(accountLinks.findByMemberIdAndPurpose(MEMBER_ID, Purpose.PREMIUM_PAYMENT)).thenReturn(
			Optional.of(existing));

		when(existing.getVersion()).thenReturn(3L);

		WonbankAccountLinkPreparation prepared = prepare();

		assertThat(prepared.expectedVersion()).isEqualTo(3L);

		org.mockito.InOrder order = inOrder(entityManager, existing);
		order.verify(entityManager).refresh(memberLink);
		order.verify(entityManager).refresh(existing);
		order.verify(existing).getVersion();
	}

	@Test
	@DisplayName("원뱅킹 회원 연결이 없으면 계좌 설정을 준비하지 않는다")
	void rejectsMissingMemberLink() {
		when(memberLinks.findByMemberId(MEMBER_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(this::prepare).isInstanceOfSatisfying(WonbankAccountLinkException.class, exception -> {
			assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
			assertThat(exception.getCode()).isEqualTo("WONBANK_MEMBER_LINK_REQUIRED");
		});

		verifyNoInteractions(accountLinks, entityManager);
	}

	@Test
	@DisplayName("근로자 권한 검사가 실패하면 회원 연결을 조회하지 않는다")
	void rejectsUnauthorizedMember() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.FORBIDDEN);

		doThrow(failure).when(members).requireWorker(MEMBER_ID);

		assertThatThrownBy(this::prepare).isSameAs(failure);

		verifyNoInteractions(memberLinks, accountLinks, entityManager);
	}

	@Test
	@DisplayName("잘못된 계좌 참조값은 DB 조회 전에 400으로 거절한다")
	void rejectsInvalidReference() {
		assertThatThrownBy(
			() -> service.prepare(MEMBER_ID, Purpose.PREMIUM_PAYMENT, "invalid", GRANT_REF)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
				assertThat(exception.getCode()).isEqualTo("INVALID_ACCOUNT_LINK_REQUEST");
			});

		verifyNoInteractions(memberLinks, accountLinks, entityManager);
	}

	@Test
	@DisplayName("용도가 없으면 DB 조회 전에 거절한다")
	void rejectsMissingPurpose() {
		assertThatThrownBy(() -> service.prepare(MEMBER_ID, null, ACCOUNT_REF, GRANT_REF)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class,
			exception -> assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

		verifyNoInteractions(memberLinks, accountLinks, entityManager);
	}

	private void givenMemberLink() {
		when(memberLinks.findByMemberId(MEMBER_ID)).thenReturn(Optional.of(memberLink));

		when(memberLink.getId()).thenReturn(7L);
		when(memberLink.getWonbankLinkId()).thenReturn(9L);
		when(memberLink.getWonbankCustomerRef()).thenReturn(CUSTOMER_REF);
	}

	private WonbankAccountLinkPreparation prepare() {
		return service.prepare(MEMBER_ID, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, GRANT_REF);
	}
}