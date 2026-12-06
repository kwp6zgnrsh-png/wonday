package com.wonday.insurance.banklink;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationRequest;
import com.wonday.insurance.banking.WonbankAccountGrantVerificationResponse;
import com.wonday.insurance.banking.WonbankCommunicationException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banking.WonbankMemberLinkResponse;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 계좌 연결 저장 서비스 단위 테스트")
class WonbankAccountLinkStoreTest {

	private static final long MEMBER_ID = 42L;
	private static final long MEMBER_LINK_ID = 7L;
	private static final long REMOTE_LINK_ID = 9L;

	private static final String CUSTOMER_REF = "11111111-1111-4111-8111-111111111111";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String OTHER_REF = "44444444-4444-4444-8444-444444444444";

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 0, 0, 0, 123_456_000);

	private static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

	@Mock
	private MemberAccessService members;

	@Mock
	private WonbankMemberLinkRepository memberLinks;

	@Mock
	private WonbankAccountLinkRepository accountLinks;

	@Mock
	private EntityManager entityManager;

	private WonbankAccountLinkStore store;
	private WonbankMemberLink memberLink;

	@BeforeEach
	void setUp() {
		store = new WonbankAccountLinkStore(members, memberLinks, accountLinks, entityManager, CLOCK);

		memberLink = WonbankMemberLink.confirmed(MEMBER_ID,
			new WonbankMemberLinkResponse(REMOTE_LINK_ID, CUSTOMER_REF, "INSURANCE", Long.toString(MEMBER_ID)),
			NOW.minusDays(1));

		ReflectionTestUtils.setField(memberLink, "id", MEMBER_LINK_ID);
	}

	@Test
	@DisplayName("최초 연결은 검증된 계좌와 동의를 보험 회원 연결에 저장한다")
	void createsAccountSetting() {
		givenMemberLink();
		givenExisting(null);

		when(accountLinks.saveAndFlush(any(WonbankAccountLink.class))).thenAnswer(
			invocation -> invocation.getArgument(0));

		WonbankAccountLink saved = store.confirm(preparation(null), response());

		assertThat(saved.getMemberId()).isEqualTo(MEMBER_ID);
		assertThat(saved.getMemberLinkId()).isEqualTo(MEMBER_LINK_ID);
		assertThat(saved.getPurpose()).isEqualTo(Purpose.PAYOUT_RECEIVE);
		assertThat(saved.getAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(saved.getGrantRef()).isEqualTo(GRANT_REF);
		assertThat(saved.getVerifiedAt()).isEqualTo(NOW.minusSeconds(1));
		assertThat(saved.getLinkedAt()).isEqualTo(NOW);
		assertThat(saved.isConfigured()).isTrue();

		ArgumentCaptor<WonbankAccountLink> captor = ArgumentCaptor.forClass(WonbankAccountLink.class);

		verify(accountLinks).saveAndFlush(captor.capture());
		assertThat(captor.getValue()).isSameAs(saved);

		InOrder order = inOrder(members, memberLinks, accountLinks, entityManager);

		order.verify(members).lockWorker(MEMBER_ID);
		order.verify(members).requireWorker(MEMBER_ID);
		order.verify(memberLinks).findLockedByMemberId(MEMBER_ID);
		order.verify(entityManager).refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);
		order.verify(accountLinks).findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PAYOUT_RECEIVE);
		order.verify(accountLinks).saveAndFlush(saved);
	}

	@Test
	@DisplayName("기존 설정의 버전이 같으면 검증 정보를 갱신한다")
	void updatesExistingSetting() {
		WonbankAccountLink existing = existingSetting();
		LocalDateTime originalLinkedAt = existing.getLinkedAt();

		givenMemberLink();
		givenExisting(existing);

		WonbankAccountLink saved = store.confirm(preparation(3L), response());

		assertThat(saved).isSameAs(existing);
		assertThat(saved.getLinkedAt()).isEqualTo(originalLinkedAt);
		assertThat(saved.getVerifiedAt()).isEqualTo(NOW.minusSeconds(1));

		verify(entityManager).refresh(existing, LockModeType.PESSIMISTIC_WRITE);
		verify(accountLinks).flush();
		verify(accountLinks, never()).saveAndFlush(any(WonbankAccountLink.class));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("최초 등록 경합 또는 기존 설정 버전 변경을 409로 거절한다")
	void rejectsConcurrentSettingChange(boolean initiallyAbsent) {
		WonbankAccountLink existing = existingSetting();

		givenMemberLink();
		givenExisting(existing);

		// 현재 버전은 3이다.
		// null이면 준비 후 다른 요청이 최초 등록했고,
		// 2이면 준비 후 다른 요청이 설정을 변경한 상황이다.
		Long expectedVersion = initiallyAbsent ? null : 2L;

		assertConflict(preparation(expectedVersion), response(), "WONBANK_ACCOUNT_SETTING_CHANGED");

		assertThat(existing.getVerifiedAt()).isEqualTo(NOW.minusMinutes(2));

		verify(accountLinks, never()).flush();
		verify(accountLinks, never()).saveAndFlush(any(WonbankAccountLink.class));
	}

	@Test
	@DisplayName("준비 시점에 있던 설정이 사라졌으면 다시 생성하지 않는다")
	void rejectsMissingExistingSetting() {
		givenMemberLink();
		givenExisting(null);

		assertConflict(preparation(3L), response(), "WONBANK_ACCOUNT_SETTING_CHANGED");

		verify(accountLinks, never()).saveAndFlush(any(WonbankAccountLink.class));
	}

	@Test
	@DisplayName("원격 검증 중 회원 연결이 사라지면 저장하지 않는다")
	void rejectsMissingMemberLink() {
		when(memberLinks.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.empty());

		assertConflict(preparation(null), response(), "WONBANK_MEMBER_LINK_CHANGED");

		verifyNoInteractions(accountLinks);
	}

	@Test
	@DisplayName("잠금 후 다시 읽은 회원 연결이 변경됐으면 저장하지 않는다")
	void rejectsChangedMemberLinkAfterRefresh() {
		givenMemberLink();

		doAnswer(invocation -> {
			ReflectionTestUtils.setField(memberLink, "wonbankCustomerRef", OTHER_REF);
			return null;
		}).when(entityManager).refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);

		assertConflict(preparation(null), response(), "WONBANK_MEMBER_LINK_CHANGED");

		verifyNoInteractions(accountLinks);
	}

	@Test
	@DisplayName("원격 검증 후 현재 역할이 근로자가 아니면 저장하지 않는다")
	void rejectsChangedRole() {
		doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(members).requireWorker(MEMBER_ID);

		assertThatThrownBy(() -> store.confirm(preparation(null), response())).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode().value()).isEqualTo(403));

		verify(members).lockWorker(MEMBER_ID);
		verifyNoInteractions(memberLinks, accountLinks);
	}

	@Test
	@DisplayName("검증 당시 유효했어도 저장 전에 만료되면 거절한다")
	void rejectsExpirationBeforeStore() {
		givenMemberLink();
		givenExisting(null);

		WonbankAccountGrantVerificationResponse expired = new WonbankAccountGrantVerificationResponse(REMOTE_LINK_ID,
			Long.toString(MEMBER_ID), CUSTOMER_REF, ACCOUNT_REF, GRANT_REF, Purpose.PAYOUT_RECEIVE, "v1",
			NOW.minusSeconds(1).atOffset(ZoneOffset.UTC), NOW.minusSeconds(2).atOffset(ZoneOffset.UTC));

		assertConflict(preparation(null), expired, "WONBANK_ACCOUNT_GRANT_EXPIRED");

		verify(accountLinks, never()).saveAndFlush(any(WonbankAccountLink.class));
	}

	@Test
	@DisplayName("요청과 다른 동의 응답은 DB 접근 전에 거절한다")
	void rejectsMismatchedResponseBeforeDatabaseAccess() {
		WonbankAccountGrantVerificationResponse mismatched = new WonbankAccountGrantVerificationResponse(REMOTE_LINK_ID,
			Long.toString(MEMBER_ID), CUSTOMER_REF, ACCOUNT_REF, OTHER_REF, Purpose.PAYOUT_RECEIVE, "v1", null,
			NOW.minusSeconds(1).atOffset(ZoneOffset.UTC));

		assertThatThrownBy(() -> store.confirm(preparation(null), mismatched)).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INVALID_RESPONSE));

		verifyNoInteractions(members, memberLinks, accountLinks, entityManager);
	}

	@Test
	@DisplayName("이전 검증 결과는 기존 설정에 반영하지 않는다")
	void rejectsOlderVerification() {
		WonbankAccountLink existing = existingSetting();
		givenMemberLink();
		givenExisting(existing);

		WonbankAccountGrantVerificationResponse old = new WonbankAccountGrantVerificationResponse(REMOTE_LINK_ID,
			Long.toString(MEMBER_ID), CUSTOMER_REF, ACCOUNT_REF, GRANT_REF, Purpose.PAYOUT_RECEIVE, "v1", null,
			NOW.minusMinutes(3).atOffset(ZoneOffset.UTC));

		assertConflict(preparation(3L), old, "WONBANK_ACCOUNT_SETTING_CHANGED");

		assertThat(existing.getVerifiedAt()).isEqualTo(NOW.minusMinutes(2));

		verify(accountLinks, never()).flush();
	}

	@Test
	@DisplayName("DB 저장 실패를 성공으로 처리하지 않고 호출자에게 전달한다")
	void propagatesStorageFailure() {
		givenMemberLink();
		givenExisting(null);

		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 저장 실패");

		when(accountLinks.saveAndFlush(any(WonbankAccountLink.class))).thenThrow(failure);

		assertThatThrownBy(() -> store.confirm(preparation(null), response())).isSameAs(failure);
	}

	private void givenMemberLink() {
		when(memberLinks.findLockedByMemberId(MEMBER_ID)).thenReturn(Optional.of(memberLink));
	}

	private void givenExisting(@Nullable WonbankAccountLink existing) {
		when(accountLinks.findForUpdateByMemberIdAndPurpose(MEMBER_ID, Purpose.PAYOUT_RECEIVE)).thenReturn(
			Optional.ofNullable(existing));
	}

	private WonbankAccountLinkPreparation preparation(@Nullable Long expectedVersion) {
		return new WonbankAccountLinkPreparation(MEMBER_ID, MEMBER_LINK_ID, REMOTE_LINK_ID, CUSTOMER_REF,
			new WonbankAccountGrantVerificationRequest(Long.toString(MEMBER_ID), ACCOUNT_REF, GRANT_REF,
				Purpose.PAYOUT_RECEIVE), expectedVersion);
	}

	private WonbankAccountGrantVerificationResponse response() {
		return new WonbankAccountGrantVerificationResponse(REMOTE_LINK_ID, Long.toString(MEMBER_ID), CUSTOMER_REF,
			ACCOUNT_REF, GRANT_REF, Purpose.PAYOUT_RECEIVE, "v1", null, NOW.minusSeconds(1).atOffset(ZoneOffset.UTC));
	}

	private WonbankAccountLink existingSetting() {
		WonbankAccountLink existing = WonbankAccountLink.connect(MEMBER_ID, MEMBER_LINK_ID, Purpose.PAYOUT_RECEIVE,
			ACCOUNT_REF, GRANT_REF, "v1", null, NOW.minusMinutes(2), NOW.minusMinutes(1));

		ReflectionTestUtils.setField(existing, "id", 88L);
		ReflectionTestUtils.setField(existing, "version", 3L);

		return existing;
	}

	private void assertConflict(WonbankAccountLinkPreparation preparation,
		WonbankAccountGrantVerificationResponse response, String expectedCode) {
		assertThatThrownBy(() -> store.confirm(preparation, response)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
				assertThat(exception.getCode()).isEqualTo(expectedCode);
			});
	}
}