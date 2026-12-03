package com.wonday.wonbankapi.accountgrant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantResponse;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험 금융거래 동의 목적 제한 단위 테스트")
class AccountGrantFinancialScopeServiceTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final Long LINK_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;

	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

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

		link = createLink(ServiceCode.INSURANCE);

		account = TestFixtures.account(CUSTOMER_ID);

		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);
		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"PREMIUM_PAYMENT", "PAYOUT_RECEIVE"})
	@DisplayName("보험 연결에는 요청한 목적의 금융 동의를 생성한다")
	void createsInsuranceFinancialGrant(Scope scope) {
		prepareAccount();

		when(grants.findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID, scope)).thenReturn(
			Optional.empty());

		when(grants.saveAndFlush(any(AccountAccessGrant.class))).thenAnswer(invocation -> invocation.getArgument(0));

		AccountGrantResponse response = service.create(CUSTOMER_ID, request(scope));

		ArgumentCaptor<AccountAccessGrant> captor = ArgumentCaptor.forClass(AccountAccessGrant.class);

		verify(grants).saveAndFlush(captor.capture());

		AccountAccessGrant saved = captor.getValue();

		assertThat(saved.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(saved.getLinkId()).isEqualTo(LINK_ID);
		assertThat(saved.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(saved.getServiceCode()).isEqualTo(ServiceCode.INSURANCE);
		assertThat(saved.getScope()).isEqualTo(scope);
		assertThat(saved.getConsentVersion()).isEqualTo("v1");
		assertThat(saved.getGrantedAt()).isEqualTo(TestFixtures.nowUtc());
		assertThat(saved.getExpiresAt()).isNull();
		assertThat(saved.getRevokedAt()).isNull();

		assertThat(response.grantRef()).isEqualTo(saved.getGrantRef());
		assertThat(response.serviceCode()).isEqualTo(ServiceCode.INSURANCE);
		assertThat(response.scope()).isEqualTo(scope);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.grantedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		verify(grants).findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID, scope);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"PREMIUM_PAYMENT", "PAYOUT_RECEIVE"})
	@DisplayName("농업 회원 연결에는 보험 금융거래 동의를 생성할 수 없다")
	void rejectsInsuranceScopeForFarmLink(Scope scope) {
		link = createLink(ServiceCode.FARM);

		prepareCustomerAndLink();

		assertHttpStatus(scope, 400);

		verifyNoInteractions(accounts, grants);
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("기존 계좌 확인 동의는 농업과 보험 연결 모두에 계속 허용한다")
	void preservesAccountVerificationScope(ServiceCode serviceCode) {
		link = createLink(serviceCode);

		prepareAccount();

		when(grants.findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID,
			Scope.ACCOUNT_VERIFY)).thenReturn(Optional.empty());

		when(grants.saveAndFlush(any(AccountAccessGrant.class))).thenAnswer(invocation -> invocation.getArgument(0));

		AccountGrantResponse response = service.create(CUSTOMER_ID, request(Scope.ACCOUNT_VERIFY));

		assertThat(response.scope()).isEqualTo(Scope.ACCOUNT_VERIFY);
		assertThat(response.serviceCode()).isEqualTo(serviceCode);

		verify(grants).saveAndFlush(any(AccountAccessGrant.class));
	}

	@ParameterizedTest
	@EnumSource(value = AccountType.class, names = {"CUSTOMER"}, mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("개인용 계좌가 아니면 보험료 출금 동의를 생성할 수 없다")
	void rejectsNonCustomerAccount(AccountType type) {
		prepareAccount();

		ReflectionTestUtils.setField(account, "accountType", type);

		assertHttpStatus(Scope.PREMIUM_PAYMENT, 409);

		verifyNoInteractions(grants);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"PREMIUM_PAYMENT", "PAYOUT_RECEIVE"})
	@DisplayName("원화 계좌가 아니면 보험 금융거래 동의를 생성할 수 없다")
	void rejectsNonKrwAccount(Scope scope) {
		prepareAccount();

		ReflectionTestUtils.setField(account, "currency", "USD");

		assertHttpStatus(scope, 409);

		verifyNoInteractions(grants);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"PREMIUM_PAYMENT", "PAYOUT_RECEIVE"})
	@DisplayName("같은 연결과 계좌에 동일 목적의 미철회 동의가 있으면 거절한다")
	void rejectsDuplicateFinancialGrant(Scope scope) {
		prepareAccount();

		AccountAccessGrant existing = new AccountAccessGrant(LINK_ID, CUSTOMER_ID, ServiceCode.INSURANCE, ACCOUNT_ID,
			scope, "v1", TestFixtures.nowUtc().minusDays(1), null);

		when(grants.findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID, scope)).thenReturn(
			Optional.of(existing));

		assertHttpStatus(scope, 409);

		verify(grants, never()).saveAndFlush(any(AccountAccessGrant.class));
	}

	private ExternalMemberLink createLink(ServiceCode serviceCode) {
		ExternalMemberLink created = new ExternalMemberLink(CUSTOMER_ID, serviceCode, "42",
			TestFixtures.nowUtc().minusDays(1));

		ReflectionTestUtils.setField(created, "id", LINK_ID);

		return created;
	}

	private AccountGrantRequest request(Scope scope) {
		return new AccountGrantRequest(LINK_ID, ACCOUNT_REF, scope, "v1", null);
	}

	private void prepareCustomerAndLink() {
		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));

		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(link));
	}

	private void prepareAccount() {
		prepareCustomerAndLink();

		when(accounts.findForGrantByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID)).thenReturn(Optional.of(account));
	}

	private void assertHttpStatus(Scope scope, int expectedStatus) {
		assertThatThrownBy(() -> service.create(CUSTOMER_ID, request(scope))).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}