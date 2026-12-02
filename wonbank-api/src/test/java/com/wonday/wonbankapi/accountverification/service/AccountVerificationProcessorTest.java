package com.wonday.wonbankapi.accountverification.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.accountverification.dto.AccountVerificationRequest;
import com.wonday.wonbankapi.accountverification.dto.AccountVerificationResponse;
import com.wonday.wonbankapi.accountverification.entity.AccountVerification;
import com.wonday.wonbankapi.accountverification.entity.AccountVerification.Result;
import com.wonday.wonbankapi.accountverification.repository.AccountVerificationRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("계좌 확인 검증 처리")
class AccountVerificationProcessorTest {

	private static final Long REQUEST_ID = 1000L;
	private static final Long CUSTOMER_ID = 1L;
	private static final Long LINK_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;
	private static final Long GRANT_ID = 200L;

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private ExternalMemberLinkRepository links;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private AccountAccessGrantRepository grants;

	@Mock
	private AccountVerificationRepository verifications;

	private AccountVerificationProcessor processor;

	private BankCustomer customer;
	private ExternalMemberLink link;
	private BankAccount account;
	private AccountAccessGrant grant;
	private AccountVerificationRequest request;

	@BeforeEach
	void setUp() {
		processor = new AccountVerificationProcessor(customers, links, accounts, grants, verifications,
			TestFixtures.CLOCK);

		customer = TestFixtures.customer(CUSTOMER_ID);

		link = new ExternalMemberLink(CUSTOMER_ID, ServiceCode.FARM, "42", TestFixtures.nowUtc().minusDays(2));
		ReflectionTestUtils.setField(link, "id", LINK_ID);

		account = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);

		grant = new AccountAccessGrant(LINK_ID, CUSTOMER_ID, ServiceCode.FARM, ACCOUNT_ID, Scope.ACCOUNT_VERIFY, "v1",
			TestFixtures.nowUtc().minusDays(1), TestFixtures.nowUtc().plusDays(1));
		ReflectionTestUtils.setField(grant, "id", GRANT_ID);

		request = new AccountVerificationRequest("42", grant.getGrantRef(), account.getAccountRef());
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("서비스·회원·동의·계좌가 일치하면 확인 성공을 기록한다")
	void verifiesAuthorizedAccount(ServiceCode serviceCode) {
		ReflectionTestUtils.setField(link, "serviceCode", serviceCode);
		ReflectionTestUtils.setField(grant, "serviceCode", serviceCode);
		stubAll(serviceCode);

		AccountVerificationResponse response = processor.verify(REQUEST_ID, serviceCode, request);

		assertThat(response.result()).isEqualTo(Result.VERIFIED);
		assertThat(response.accountRef()).isEqualTo(account.getAccountRef());
		assertThat(response.bankCode()).isEqualTo("020");
		assertThat(response.failureCode()).isNull();
		assertThat(response.checkedAt()).isEqualTo(
			TestFixtures.nowUtc().atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
		assertThat(response.checkedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		AccountVerification saved = capturedVerification();

		assertThat(saved.getRequestId()).isEqualTo(REQUEST_ID);
		assertThat(saved.getClientService()).isEqualTo(ClientService.valueOf(serviceCode.name()));
		assertThat(saved.getGrantId()).isEqualTo(GRANT_ID);
		assertThat(saved.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(saved.getCheckedAt()).isEqualTo(TestFixtures.nowUtc());
		assertThat(saved.getVerificationRef()).isEqualTo(response.verificationRef());
	}

	@ParameterizedTest
	@ValueSource(strings = {"target", "customer", "link", "account", "grant"})
	@DisplayName("필요한 자원이 없으면 동일한 권한 없음 결과를 기록한다")
	void rejectsMissingResource(String missing) {
		if (missing.equals("target")) {
			when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.FARM, "42")).thenReturn(
				Optional.empty());
		} else {
			stubTarget(ServiceCode.FARM);

			when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(
				missing.equals("customer") ? Optional.empty() : Optional.of(customer));

			if (!missing.equals("customer")) {
				when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(
					missing.equals("link") ? Optional.empty() : Optional.of(link));
			}

			if (missing.equals("account") || missing.equals("grant")) {
				when(accounts.findForGrantByAccountRefAndCustomerId(request.accountRef(), CUSTOMER_ID)).thenReturn(
					missing.equals("account") ? Optional.empty() : Optional.of(account));
			}

			if (missing.equals("grant")) {
				when(grants.findForVerificationByGrantRefAndCustomerId(request.grantRef(), CUSTOMER_ID)).thenReturn(
					Optional.empty());
			}
		}

		assertUnauthorized();
	}

	@ParameterizedTest
	@ValueSource(strings = {"revoked", "service", "member"})
	@DisplayName("잠금 후 회원 연결이 철회되거나 요청과 다르면 거부한다")
	void rejectsInvalidLink(String invalidCase) {
		stubTarget(ServiceCode.FARM);

		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(link));

		switch (invalidCase) {
			case "revoked" -> link.revoke(TestFixtures.nowUtc());
			case "service" -> ReflectionTestUtils.setField(link, "serviceCode", ServiceCode.INSURANCE);
			case "member" -> ReflectionTestUtils.setField(link, "externalMemberId", "43");
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		assertUnauthorized();
		verifyNoInteractions(accounts, grants);
	}

	@ParameterizedTest
	@ValueSource(strings = {"link", "account", "service", "scope", "version", "expired", "revoked", "future"})
	@DisplayName("동의의 연결·계좌·서비스·목적·버전·유효기간을 검증한다")
	void rejectsInvalidGrant(String invalidCase) {
		stubAll(ServiceCode.FARM);
		LocalDateTime now = TestFixtures.nowUtc();

		switch (invalidCase) {
			case "link" -> ReflectionTestUtils.setField(grant, "linkId", 999L);
			case "account" -> ReflectionTestUtils.setField(grant, "accountId", 999L);
			case "service" -> ReflectionTestUtils.setField(grant, "serviceCode", ServiceCode.INSURANCE);
			case "scope" -> ReflectionTestUtils.setField(grant, "scope", Scope.BALANCE_READ);
			case "version" -> ReflectionTestUtils.setField(grant, "consentVersion", "v2");
			case "expired" -> ReflectionTestUtils.setField(grant, "expiresAt", now);
			case "revoked" -> grant.revoke(now.minusMinutes(1));
			case "future" -> ReflectionTestUtils.setField(grant, "grantedAt", now.plusMinutes(1));
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		assertUnauthorized();
	}

	@Test
	@DisplayName("만료 시각이 없는 유효한 동의로 계좌를 확인할 수 있다")
	void acceptsGrantWithoutExpiration() {
		ReflectionTestUtils.setField(grant, "expiresAt", null);
		stubAll(ServiceCode.FARM);

		AccountVerificationResponse response = processor.verify(REQUEST_ID, ServiceCode.FARM, request);

		assertThat(response.result()).isEqualTo(Result.VERIFIED);
		assertThat(capturedVerification().getGrantId()).isEqualTo(GRANT_ID);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객은 사용 불가 결과를 기록한다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		ReflectionTestUtils.setField(customer, "status", status);
		stubAll(ServiceCode.FARM);

		assertInactive();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("개인 고객이 아니면 사용 불가 결과를 기록한다")
	void rejectsNonIndividualCustomer(CustomerType type) {
		ReflectionTestUtils.setField(customer, "customerType", type);
		stubAll(ServiceCode.FARM);

		assertInactive();
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·폐쇄 계좌는 사용 불가 결과를 기록한다")
	void rejectsInactiveAccount(AccountStatus status) {
		ReflectionTestUtils.setField(account, "status", status);
		stubAll(ServiceCode.FARM);

		assertInactive();
	}

	private void assertUnauthorized() {
		AccountVerificationResponse response = processor.verify(REQUEST_ID, ServiceCode.FARM, request);

		assertThat(response.result()).isEqualTo(Result.NOT_AUTHORIZED);
		assertThat(response.failureCode()).isEqualTo("ACCOUNT_VERIFICATION_NOT_AUTHORIZED");
		assertThat(response.accountRef()).isNull();
		assertThat(response.bankCode()).isNull();

		assertRejectedRecord(Result.NOT_AUTHORIZED);
	}

	private void assertInactive() {
		AccountVerificationResponse response = processor.verify(REQUEST_ID, ServiceCode.FARM, request);

		assertThat(response.result()).isEqualTo(Result.INACTIVE);
		assertThat(response.failureCode()).isEqualTo("RESOURCE_INACTIVE");
		assertThat(response.accountRef()).isNull();
		assertThat(response.bankCode()).isNull();

		assertRejectedRecord(Result.INACTIVE);
	}

	private void assertRejectedRecord(Result result) {
		AccountVerification saved = capturedVerification();

		assertThat(saved.getRequestId()).isEqualTo(REQUEST_ID);
		assertThat(saved.getClientService()).isEqualTo(ClientService.FARM);
		assertThat(saved.getResult()).isEqualTo(result);
		assertThat(saved.getGrantId()).isNull();
		assertThat(saved.getAccountId()).isNull();
		assertThat(saved.getBankCode()).isNull();
	}

	private AccountVerification capturedVerification() {
		ArgumentCaptor<AccountVerification> captor = ArgumentCaptor.forClass(AccountVerification.class);

		verify(verifications).saveAndFlush(captor.capture());

		return captor.getValue();
	}

	private void stubTarget(ServiceCode serviceCode) {
		when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(serviceCode, "42")).thenReturn(
			Optional.of(new Target(LINK_ID, CUSTOMER_ID)));
	}

	private void stubAll(ServiceCode serviceCode) {
		stubTarget(serviceCode);

		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(link));
		when(accounts.findForGrantByAccountRefAndCustomerId(request.accountRef(), CUSTOMER_ID)).thenReturn(
			Optional.of(account));
		when(grants.findForVerificationByGrantRefAndCustomerId(request.grantRef(), CUSTOMER_ID)).thenReturn(
			Optional.of(grant));
	}

	private record Target(Long id, Long customerId) implements VerificationTarget {

		@Override
		public Long getId() {
			return id;
		}

		@Override
		public Long getCustomerId() {
			return customerId;
		}
	}
}