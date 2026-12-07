package com.wonday.wonbankapi.accountgrant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationResponse;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;
import com.wonday.wonbankapi.support.TestFixtures;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험 서버 계좌 동의 검증 서비스 단위 테스트")
class AccountGrantVerificationServiceTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final Long LINK_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;

	private static final String MEMBER_ID = "65";

	private static final String ACCOUNT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String GRANT_REF = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private ExternalMemberLinkRepository links;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private AccountAccessGrantRepository grants;

	@Mock
	private EntityManager entityManager;

	private AccountGrantVerificationService service;

	private BankCustomer customer;
	private ExternalMemberLink link;
	private BankAccount account;
	private AccountAccessGrant grant;

	@BeforeEach
	void setUp() {
		service = new AccountGrantVerificationService(customers, links, accounts, grants, entityManager,
			TestFixtures.CLOCK);

		customer = TestFixtures.customer(CUSTOMER_ID);

		link = new ExternalMemberLink(CUSTOMER_ID, ServiceCode.INSURANCE, MEMBER_ID,
			TestFixtures.nowUtc().minusDays(2));
		ReflectionTestUtils.setField(link, "id", LINK_ID);

		account = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);
		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);

		grant = new AccountAccessGrant(LINK_ID, CUSTOMER_ID, ServiceCode.INSURANCE, ACCOUNT_ID, Scope.PREMIUM_PAYMENT,
			"v1", TestFixtures.nowUtc().minusDays(1), null);
		ReflectionTestUtils.setField(grant, "grantRef", GRANT_REF);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"PREMIUM_PAYMENT", "PAYOUT_RECEIVE"})
	@DisplayName("두 보험 용도의 동의를 검증하고 연결 정보를 반환한다")
	void verifiesInsuranceGrant(Scope scope) {
		ReflectionTestUtils.setField(grant, "scope", scope);
		givenAllResources();

		AccountGrantVerificationResponse response = service.verify(ServiceCode.INSURANCE, request(scope));
		assertThat(response.linkId()).isEqualTo(LINK_ID);
		assertThat(response.externalMemberId()).isEqualTo(MEMBER_ID);
		assertThat(response.customerRef()).isEqualTo(customer.getCustomerRef());
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.grantRef()).isEqualTo(GRANT_REF);
		assertThat(response.scope()).isEqualTo(scope);
		assertThat(response.consentVersion()).isEqualTo("v1");
		assertThat(response.expiresAt()).isNull();

		assertThat(response.checkedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.checkedAt().toInstant()).isEqualTo(TestFixtures.nowUtc().toInstant(ZoneOffset.UTC));

		verify(grants, never()).save(any(AccountAccessGrant.class));
		verify(grants, never()).saveAndFlush(any(AccountAccessGrant.class));
	}

	@Test
	@DisplayName("만료 시각을 같은 순간의 GMT+9 시각으로 반환한다")
	void returnsExpirationInKoreaTime() {
		LocalDateTime expiresAtUtc = TestFixtures.nowUtc().plusDays(1);

		ReflectionTestUtils.setField(grant, "expiresAt", expiresAtUtc);
		givenAllResources();

		AccountGrantVerificationResponse response = service.verify(ServiceCode.INSURANCE,
			request(Scope.PREMIUM_PAYMENT));

		assertThat(response.expiresAt()).isEqualTo(
			expiresAtUtc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}

	@Test
	@DisplayName("고객부터 동의까지 순서대로 잠그고 상태를 다시 읽는다")
	void refreshesResourcesInLockOrder() {
		givenAllResources();

		service.verify(ServiceCode.INSURANCE, request(Scope.PREMIUM_PAYMENT));

		InOrder order = inOrder(customers, links, accounts, grants, entityManager);

		order.verify(links)
			.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE, MEMBER_ID);
		order.verify(customers).findForAccountGrantById(CUSTOMER_ID);
		order.verify(entityManager).refresh(customer, LockModeType.PESSIMISTIC_WRITE);

		order.verify(links).findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID);
		order.verify(entityManager).refresh(link, LockModeType.PESSIMISTIC_WRITE);

		order.verify(accounts).findForGrantByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID);
		order.verify(entityManager).refresh(account, LockModeType.PESSIMISTIC_WRITE);

		order.verify(grants).findForVerificationByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID);
		order.verify(entityManager).refresh(grant, LockModeType.PESSIMISTIC_WRITE);
	}

	@Test
	@DisplayName("고객을 다시 읽은 뒤 정지 상태라면 후속 조회 없이 거절한다")
	void rejectsCustomerSuspendedAfterRefresh() {
		givenCustomer();

		doAnswer(invocation -> {
			ReflectionTestUtils.setField(customer, "status", CustomerStatus.SUSPENDED);
			return null;
		}).when(entityManager).refresh(customer, LockModeType.PESSIMISTIC_WRITE);

		assertStatus(request(Scope.PREMIUM_PAYMENT), 403);

		verify(links, never()).findForGrantByIdAndCustomerId(anyLong(), anyLong());
		verifyNoInteractions(accounts, grants);
	}

	@Test
	@DisplayName("보험 회원 연결이 없으면 공통 403으로 거절한다")
	void rejectsMissingMemberLink() {
		when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE,
			MEMBER_ID)).thenReturn(Optional.empty());

		assertStatus(request(Scope.PREMIUM_PAYMENT), 403);

		verifyNoInteractions(customers, accounts, grants, entityManager);
	}

	@ParameterizedTest
	@MethodSource("invalidGrantFields")
	@DisplayName("동의의 소유자·연결·계좌·서비스·용도·버전이 다르면 거절한다")
	void rejectsMismatchedGrant(String field, Object value) {
		ReflectionTestUtils.setField(grant, field, value);
		givenAllResources();

		assertStatus(request(Scope.PREMIUM_PAYMENT), 403);
	}

	static Stream<Arguments> invalidGrantFields() {
		return Stream.of(Arguments.of("customerId", 999L), Arguments.of("linkId", 999L),
			Arguments.of("accountId", 999L), Arguments.of("serviceCode", ServiceCode.FARM),
			Arguments.of("scope", Scope.PAYOUT_RECEIVE), Arguments.of("consentVersion", "v2"));
	}

	@Test
	@DisplayName("철회된 동의는 거절한다")
	void rejectsRevokedGrant() {
		grant.revoke(TestFixtures.nowUtc().minusHours(1));
		givenAllResources();

		assertStatus(request(Scope.PREMIUM_PAYMENT), 403);
	}

	@Test
	@DisplayName("현재 시각이 만료 시각과 같으면 거절한다")
	void rejectsGrantAtExpiration() {
		ReflectionTestUtils.setField(grant, "expiresAt", TestFixtures.nowUtc());
		givenAllResources();

		assertStatus(request(Scope.PREMIUM_PAYMENT), 403);
	}

	@Test
	@DisplayName("동의 시작 시각이 아직 오지 않았으면 거절한다")
	void rejectsFutureGrant() {
		ReflectionTestUtils.setField(grant, "grantedAt", TestFixtures.nowUtc().plusSeconds(1));
		givenAllResources();

		assertStatus(request(Scope.PREMIUM_PAYMENT), 403);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"PREMIUM_PAYMENT", "PAYOUT_RECEIVE"}, mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("지원하지 않는 용도는 DB 조회 전에 400으로 거절한다")
	void rejectsUnsupportedScope(Scope scope) {
		assertStatus(request(scope), 400);

		verifyNoInteractions(customers, links, accounts, grants, entityManager);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "0", "-1", "065", "6 5", "0x41", "9223372036854775808"})
	@DisplayName("잘못된 보험 회원 ID는 DB 조회 전에 거절한다")
	void rejectsInvalidMemberId(String memberId) {
		AccountGrantVerificationRequest request = new AccountGrantVerificationRequest(memberId, ACCOUNT_REF, GRANT_REF,
			Scope.PREMIUM_PAYMENT);

		assertStatus(request, 400);

		verifyNoInteractions(customers, links, accounts, grants, entityManager);
	}

	@ParameterizedTest
	@ValueSource(strings = {"invalid", "1-1-1-1-1", ""})
	@DisplayName("잘못된 계좌와 동의 UUID는 DB 조회 전에 거절한다")
	void rejectsInvalidReferences(String reference) {
		assertStatus(new AccountGrantVerificationRequest(MEMBER_ID, reference, GRANT_REF, Scope.PREMIUM_PAYMENT), 400);

		assertStatus(new AccountGrantVerificationRequest(MEMBER_ID, ACCOUNT_REF, reference, Scope.PREMIUM_PAYMENT),
			400);

		verifyNoInteractions(customers, links, accounts, grants, entityManager);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"SALARY_PAYMENT", "SALARY_RECEIVE"})
	@DisplayName("농업 서버는 농업 연결에 속한 급여 출금·수령 동의를 검증한다")
	void verifiesFarmGrant(Scope scope) {
		ReflectionTestUtils.setField(link, "serviceCode", ServiceCode.FARM);
		ReflectionTestUtils.setField(grant, "serviceCode", ServiceCode.FARM);
		ReflectionTestUtils.setField(grant, "scope", scope);

		VerificationTarget target = mock(VerificationTarget.class);

		when(target.getCustomerId()).thenReturn(CUSTOMER_ID);
		when(target.getId()).thenReturn(LINK_ID);

		when(
			links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.FARM, MEMBER_ID)).thenReturn(
			Optional.of(target));

		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));

		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(link));

		when(accounts.findForGrantByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID)).thenReturn(Optional.of(account));

		when(grants.findForVerificationByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID)).thenReturn(Optional.of(grant));

		AccountGrantVerificationResponse response = service.verify(ServiceCode.FARM, request(scope));

		assertThat(response.linkId()).isEqualTo(LINK_ID);
		assertThat(response.externalMemberId()).isEqualTo(MEMBER_ID);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.grantRef()).isEqualTo(GRANT_REF);
		assertThat(response.scope()).isEqualTo(scope);

		verify(links, never()).findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE,
			MEMBER_ID);

		verify(grants, never()).save(any(AccountAccessGrant.class));
		verify(grants, never()).saveAndFlush(any(AccountAccessGrant.class));
	}

	@ParameterizedTest
	@MethodSource("crossServiceScopes")
	@DisplayName("호출 서버에 허용되지 않은 동의 목적은 DB 조회 전에 거절한다")
	void rejectsCrossServiceScope(ServiceCode serviceCode, Scope scope) {
		assertThatThrownBy(() -> service.verify(serviceCode, request(scope))).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode().value()).isEqualTo(400));

		verifyNoInteractions(customers, links, accounts, grants, entityManager);
	}

	static Stream<Arguments> crossServiceScopes() {
		return Stream.of(Arguments.of(ServiceCode.FARM, Scope.PREMIUM_PAYMENT),
			Arguments.of(ServiceCode.FARM, Scope.PAYOUT_RECEIVE),
			Arguments.of(ServiceCode.INSURANCE, Scope.SALARY_PAYMENT),
			Arguments.of(ServiceCode.INSURANCE, Scope.SALARY_RECEIVE));
	}

	private AccountGrantVerificationRequest request(Scope scope) {
		return new AccountGrantVerificationRequest(MEMBER_ID, ACCOUNT_REF, GRANT_REF, scope);
	}

	private void givenCustomer() {
		VerificationTarget target = mock(VerificationTarget.class);

		when(target.getCustomerId()).thenReturn(CUSTOMER_ID);

		when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE,
			MEMBER_ID)).thenReturn(Optional.of(target));

		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
	}

	private void givenAllResources() {
		givenCustomer();

		VerificationTarget target = links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(
			ServiceCode.INSURANCE, MEMBER_ID).orElseThrow();

		when(target.getId()).thenReturn(LINK_ID);

		// 준비 과정의 조회 기록은 잠금 순서 검증에서 제외한다.
		clearInvocations(links);

		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(link));

		when(accounts.findForGrantByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID)).thenReturn(Optional.of(account));

		when(grants.findForVerificationByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID)).thenReturn(Optional.of(grant));
	}

	private void assertStatus(AccountGrantVerificationRequest request, int expectedStatus) {
		assertThatThrownBy(() -> service.verify(ServiceCode.INSURANCE, request)).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}