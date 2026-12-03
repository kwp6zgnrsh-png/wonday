package com.wonday.wonbankapi.accountgrant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantResponse;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("계좌 확인 동의 생성 서비스 단위 테스트")
class AccountGrantServiceTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final Long LINK_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;

	private static final String ACCOUNT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private ExternalMemberLinkRepository links;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private AccountAccessGrantRepository grants;

	private AccountGrantService service;
	private BankCustomer customer;
	private ExternalMemberLink link;
	private BankAccount account;

	@BeforeEach
	void setUp() {
		service = new AccountGrantService(customers, links, accounts, grants, TestFixtures.CLOCK);

		customer = TestFixtures.customer(CUSTOMER_ID);

		link = new ExternalMemberLink(CUSTOMER_ID, ServiceCode.FARM, "42", TestFixtures.nowUtc().minusDays(2));

		ReflectionTestUtils.setField(link, "id", LINK_ID);

		account = TestFixtures.account(CUSTOMER_ID);

		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);
		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);
		ReflectionTestUtils.setField(account, "openedAt", TestFixtures.nowUtc().minusDays(2));
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("본인 연결과 활성 계좌에 회원 연결의 서비스 구분으로 동의를 생성한다")
	void createsGrantForOwnedResources(ServiceCode serviceCode) {
		link = new ExternalMemberLink(CUSTOMER_ID, serviceCode, "42", TestFixtures.nowUtc().minusDays(2));

		ReflectionTestUtils.setField(link, "id", LINK_ID);

		givenEligibleResources();
		givenSuccessfulSave();

		AccountGrantResponse response = service.create(CUSTOMER_ID, request(null));

		ArgumentCaptor<AccountAccessGrant> captor = ArgumentCaptor.forClass(AccountAccessGrant.class);

		verify(grants).saveAndFlush(captor.capture());

		AccountAccessGrant saved = captor.getValue();

		assertThat(saved.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(saved.getLinkId()).isEqualTo(LINK_ID);
		assertThat(saved.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(saved.getServiceCode()).isEqualTo(serviceCode);
		assertThat(saved.getScope()).isEqualTo(Scope.ACCOUNT_VERIFY);
		assertThat(saved.getConsentVersion()).isEqualTo("v1");
		assertThat(saved.getExpiresAt()).isNull();

		assertThat(response.grantRef()).isEqualTo(saved.getGrantRef());
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.serviceCode()).isEqualTo(serviceCode);
		assertThat(response.expiresAt()).isNull();
		assertThat(response.revokedAt()).isNull();
	}

	@Test
	@DisplayName("동의 시각과 만료 시각은 UTC 마이크로초로 저장하고 응답은 GMT+9로 반환한다")
	void storesUtcAndReturnsKst() {
		givenEligibleResources();
		givenSuccessfulSave();

		OffsetDateTime expiresAt = OffsetDateTime.parse("2026-12-03T00:00:00.123456789+09:00");

		AccountGrantResponse response = service.create(CUSTOMER_ID, request(expiresAt));

		ArgumentCaptor<AccountAccessGrant> captor = ArgumentCaptor.forClass(AccountAccessGrant.class);

		verify(grants).saveAndFlush(captor.capture());

		AccountAccessGrant saved = captor.getValue();

		assertThat(saved.getGrantedAt()).isEqualTo(LocalDateTime.parse("2026-12-01T15:00:00.123456"));

		assertThat(saved.getExpiresAt()).isEqualTo(LocalDateTime.parse("2026-12-02T15:00:00.123456"));

		assertThat(response.grantedAt()).isEqualTo(OffsetDateTime.parse("2026-12-02T00:00:00.123456+09:00"));

		assertThat(response.expiresAt()).isEqualTo(expiresAt.truncatedTo(ChronoUnit.MICROS));
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"ACCOUNT_VERIFY", "PREMIUM_PAYMENT", "PAYOUT_RECEIVE", "SALARY_PAYMENT",
		"SALARY_RECEIVE"}, mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("지원하지 않는 동의 목적은 DB 조회 전에 거부한다")
	void rejectsUnsupportedScope(Scope scope) {
		AccountGrantRequest request = new AccountGrantRequest(LINK_ID, ACCOUNT_REF, scope, "v1", null);

		assertRejected(request, HttpStatus.BAD_REQUEST);

		verifyNoInteractions(customers, links, accounts, grants);
	}

	@Test
	@DisplayName("서버가 지원하지 않는 동의 버전은 DB 조회 전에 거부한다")
	void rejectsUnsupportedConsentVersion() {
		AccountGrantRequest request = new AccountGrantRequest(LINK_ID, ACCOUNT_REF, Scope.ACCOUNT_VERIFY, "v2", null);

		assertRejected(request, HttpStatus.BAD_REQUEST);

		verifyNoInteractions(customers, links, accounts, grants);
	}

	@Test
	@DisplayName("DB에 없는 로그인 고객은 401로 거부한다")
	void rejectsMissingCustomer() {
		assertRejected(request(null), HttpStatus.UNAUTHORIZED);

		verifyNoInteractions(links, accounts, grants);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴 고객은 동의를 생성할 수 없다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		customer = TestFixtures.customer(CUSTOMER_ID, status, CustomerType.INDIVIDUAL);

		givenCustomer();

		assertRejected(request(null), HttpStatus.FORBIDDEN);

		verifyNoInteractions(links, accounts, grants);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("법인과 시스템 고객은 개인 계좌 동의 API를 사용할 수 없다")
	void rejectsNonIndividualCustomer(CustomerType type) {
		customer = TestFixtures.customer(CUSTOMER_ID, CustomerStatus.ACTIVE, type);

		givenCustomer();

		assertRejected(request(null), HttpStatus.FORBIDDEN);

		verifyNoInteractions(links, accounts, grants);
	}

	@Test
	@DisplayName("본인 소유로 조회되지 않는 회원 연결은 404로 거부한다")
	void rejectsMissingOwnedLink() {
		givenCustomer();

		assertRejected(request(null), HttpStatus.NOT_FOUND);

		verify(links).findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID);

		verifyNoInteractions(accounts, grants);
	}

	@Test
	@DisplayName("철회된 회원 연결에는 동의를 생성하지 않는다")
	void rejectsRevokedLink() {
		link.revoke(TestFixtures.nowUtc().minusMinutes(1));

		givenCustomer();
		givenLink();

		assertRejected(request(null), HttpStatus.CONFLICT);

		verifyNoInteractions(accounts, grants);
	}

	@Test
	@DisplayName("본인 소유로 조회되지 않는 계좌는 404로 거부한다")
	void rejectsMissingOwnedAccount() {
		givenCustomer();
		givenLink();

		assertRejected(request(null), HttpStatus.NOT_FOUND);

		verify(accounts).findForGrantByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID);

		verifyNoInteractions(grants);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 폐쇄 계좌에는 동의를 생성하지 않는다")
	void rejectsInactiveAccount(AccountStatus status) {
		ReflectionTestUtils.setField(account, "status", status);

		if (status == AccountStatus.CLOSED) {
			ReflectionTestUtils.setField(account, "closedAt", TestFixtures.nowUtc().minusMinutes(1));
		}

		givenEligibleResources();

		assertRejected(request(null), HttpStatus.CONFLICT);

		verifyNoInteractions(grants);
	}

	@ParameterizedTest
	@ValueSource(longs = {-1, 0})
	@DisplayName("현재 시각 이전 또는 같은 시각의 만료는 거부한다")
	void rejectsExpiredOrCurrentExpiry(long secondsFromNow) {
		givenEligibleResources();

		OffsetDateTime expiresAt = OffsetDateTime.parse("2026-12-02T00:00:00.123456+09:00").plusSeconds(secondsFromNow);

		assertRejected(request(expiresAt), HttpStatus.BAD_REQUEST);

		verifyNoInteractions(grants);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("철회하지 않은 동의가 있으면 만료 여부와 관계없이 재생성을 거부한다")
	void rejectsExistingUnrevokedGrant(boolean expired) {
		givenEligibleResources();

		LocalDateTime originalExpiry =
			expired ? TestFixtures.nowUtc().minusHours(1) : TestFixtures.nowUtc().plusHours(1);

		AccountAccessGrant existing = new AccountAccessGrant(LINK_ID, CUSTOMER_ID, ServiceCode.FARM, ACCOUNT_ID,
			Scope.ACCOUNT_VERIFY, "v1", TestFixtures.nowUtc().minusDays(1), originalExpiry);

		when(grants.findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID,
			Scope.ACCOUNT_VERIFY)).thenReturn(Optional.of(existing));

		assertRejected(request(null), HttpStatus.CONFLICT);

		assertThat(existing.getRevokedAt()).isNull();
		assertThat(existing.getExpiresAt()).isEqualTo(originalExpiry);

		verify(grants, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("대문자 UUID 요청도 표준 계좌 참조값으로 정규화하여 조회한다")
	void normalizesAccountRef() {
		givenEligibleResources();
		givenSuccessfulSave();

		AccountGrantRequest request = new AccountGrantRequest(LINK_ID, "AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA",
			Scope.ACCOUNT_VERIFY, "v1", null);

		AccountGrantResponse response = service.create(CUSTOMER_ID, request);

		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);

		verify(accounts).findForGrantByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID);
	}

	private AccountGrantRequest request(OffsetDateTime expiresAt) {
		return new AccountGrantRequest(LINK_ID, ACCOUNT_REF, Scope.ACCOUNT_VERIFY, "v1", expiresAt);
	}

	private void givenCustomer() {
		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
	}

	private void givenLink() {
		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(link));
	}

	private void givenEligibleResources() {
		givenCustomer();
		givenLink();

		when(accounts.findForGrantByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID)).thenReturn(Optional.of(account));
	}

	private void givenSuccessfulSave() {
		when(grants.saveAndFlush(any(AccountAccessGrant.class))).thenAnswer(invocation -> invocation.getArgument(0));
	}

	private void assertRejected(AccountGrantRequest request, HttpStatus expectedStatus) {
		assertThatThrownBy(() -> service.create(CUSTOMER_ID, request)).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(expectedStatus));
	}
}