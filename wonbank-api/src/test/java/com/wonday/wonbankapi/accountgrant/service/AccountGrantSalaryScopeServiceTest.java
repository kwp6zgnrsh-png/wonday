package com.wonday.wonbankapi.accountgrant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
@DisplayName("농업 급여 동의 목적 제한 단위 테스트")
class AccountGrantSalaryScopeServiceTest {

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
		link = createLink(ServiceCode.FARM);
		account = TestFixtures.account(CUSTOMER_ID);

		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);
		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"SALARY_PAYMENT", "SALARY_RECEIVE"})
	@DisplayName("농업 회원 연결에 요청한 목적의 급여 동의를 생성한다")
	void createsFarmSalaryGrant(Scope scope) {
		prepareAccount();
		allowNewGrant(scope);
		allowSave();

		AccountGrantResponse response = service.create(CUSTOMER_ID, request(scope));

		ArgumentCaptor<AccountAccessGrant> captor = ArgumentCaptor.forClass(AccountAccessGrant.class);

		verify(grants).saveAndFlush(captor.capture());

		AccountAccessGrant saved = captor.getValue();

		assertThat(saved.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(saved.getLinkId()).isEqualTo(LINK_ID);
		assertThat(saved.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(saved.getServiceCode()).isEqualTo(ServiceCode.FARM);
		assertThat(saved.getScope()).isEqualTo(scope);
		assertThat(saved.getConsentVersion()).isEqualTo("v1");
		assertThat(saved.getGrantedAt()).isEqualTo(TestFixtures.nowUtc());
		assertThat(saved.getExpiresAt()).isNull();
		assertThat(saved.getRevokedAt()).isNull();

		assertThat(response.grantRef()).isEqualTo(saved.getGrantRef());
		assertThat(response.linkId()).isEqualTo(LINK_ID);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.serviceCode()).isEqualTo(ServiceCode.FARM);
		assertThat(response.scope()).isEqualTo(scope);
		assertThat(response.grantedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"SALARY_PAYMENT", "SALARY_RECEIVE"})
	@DisplayName("보험 회원 연결에는 급여 동의를 생성할 수 없다")
	void rejectsSalaryScopeForInsuranceLink(Scope scope) {
		link = createLink(ServiceCode.INSURANCE);
		prepareCustomerAndLink();

		assertHttpStatus(scope, 400);

		verifyNoInteractions(accounts, grants);
	}

	@Test
	@DisplayName("동일 계좌에도 급여 출금과 수령 동의를 목적별로 별도 생성한다")
	void createsSeparateGrantsForEachSalaryPurpose() {
		prepareAccount();
		allowNewGrant(Scope.SALARY_PAYMENT);
		allowNewGrant(Scope.SALARY_RECEIVE);
		allowSave();

		AccountGrantResponse payment = service.create(CUSTOMER_ID, request(Scope.SALARY_PAYMENT));

		AccountGrantResponse receive = service.create(CUSTOMER_ID, request(Scope.SALARY_RECEIVE));

		assertThat(payment.scope()).isEqualTo(Scope.SALARY_PAYMENT);
		assertThat(receive.scope()).isEqualTo(Scope.SALARY_RECEIVE);
		assertThat(payment.grantRef()).isNotEqualTo(receive.grantRef());

		verify(grants, times(2)).saveAndFlush(any(AccountAccessGrant.class));

		verify(grants).findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID, Scope.SALARY_PAYMENT);

		verify(grants).findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID, Scope.SALARY_RECEIVE);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"SALARY_PAYMENT", "SALARY_RECEIVE"})
	@DisplayName("같은 목적의 미철회 급여 동의가 있으면 중복 생성을 거절한다")
	void rejectsDuplicateSalaryGrant(Scope scope) {
		prepareAccount();

		AccountAccessGrant existing = new AccountAccessGrant(LINK_ID, CUSTOMER_ID, ServiceCode.FARM, ACCOUNT_ID, scope,
			"v1", TestFixtures.nowUtc().minusDays(1), null);

		when(grants.findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID, scope)).thenReturn(
			Optional.of(existing));

		assertHttpStatus(scope, 409);

		verify(grants, never()).saveAndFlush(any(AccountAccessGrant.class));
	}

	@ParameterizedTest
	@EnumSource(value = AccountType.class, names = {"CUSTOMER"}, mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("개인용 계좌가 아니면 급여 출금 동의를 생성할 수 없다")
	void rejectsNonCustomerAccount(AccountType type) {
		prepareAccount();

		ReflectionTestUtils.setField(account, "accountType", type);

		assertHttpStatus(Scope.SALARY_PAYMENT, 409);

		verifyNoInteractions(grants);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"SALARY_PAYMENT", "SALARY_RECEIVE"})
	@DisplayName("원화 계좌가 아니면 급여 동의를 생성할 수 없다")
	void rejectsNonKrwAccount(Scope scope) {
		prepareAccount();

		ReflectionTestUtils.setField(account, "currency", "USD");

		assertHttpStatus(scope, 409);

		verifyNoInteractions(grants);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"SALARY_PAYMENT", "SALARY_RECEIVE"})
	@DisplayName("본인 소유로 조회되지 않는 회원 연결에는 급여 동의를 생성할 수 없다")
	void rejectsUnownedLink(Scope scope) {
		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));

		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.empty());

		assertHttpStatus(scope, 404);

		verifyNoInteractions(accounts, grants);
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

	private void allowNewGrant(Scope scope) {
		when(grants.findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(LINK_ID, ACCOUNT_ID, scope)).thenReturn(
			Optional.empty());
	}

	private void allowSave() {
		when(grants.saveAndFlush(any(AccountAccessGrant.class))).thenAnswer(invocation -> invocation.getArgument(0));
	}

	private void assertHttpStatus(Scope scope, int expectedStatus) {
		assertThatThrownBy(() -> service.create(CUSTOMER_ID, request(scope))).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}