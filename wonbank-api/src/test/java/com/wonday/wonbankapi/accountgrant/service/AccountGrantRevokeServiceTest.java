package com.wonday.wonbankapi.accountgrant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
class AccountGrantRevokeServiceTest {

	private static final Long CUSTOMER_ID = 1L;

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private AccountAccessGrantRepository grants;

	private AccountGrantRevokeService service;

	@BeforeEach
	void setUp() {
		service = new AccountGrantRevokeService(customers, grants, TestFixtures.CLOCK);
	}

	@Test
	@DisplayName("본인 동의를 UTC 마이크로초 시각으로 철회한다")
	void revokesOwnedGrant() {
		AccountAccessGrant grant = grant(null);
		stubOwnedGrant(grant);

		service.revoke(CUSTOMER_ID, grant.getGrantRef());

		assertThat(grant.getRevokedAt()).isEqualTo(TestFixtures.nowUtc());

		InOrder order = inOrder(customers, grants);
		order.verify(customers).findForAccountGrantById(CUSTOMER_ID);
		order.verify(grants).findForRevokeByGrantRefAndCustomerId(grant.getGrantRef(), CUSTOMER_ID);
		order.verify(grants).saveAndFlush(grant);
	}

	@Test
	@DisplayName("이미 철회한 동의는 기존 철회 시각을 유지한다")
	void keepsOriginalRevocationTime() {
		AccountAccessGrant grant = grant(null);
		LocalDateTime firstRevokedAt = TestFixtures.nowUtc().minusHours(1);
		grant.revoke(firstRevokedAt);
		stubOwnedGrant(grant);

		service.revoke(CUSTOMER_ID, grant.getGrantRef());

		assertThat(grant.getRevokedAt()).isEqualTo(firstRevokedAt);
		verify(grants, never()).saveAndFlush(grant);
	}

	@Test
	@DisplayName("만료된 동의도 명시적으로 철회할 수 있다")
	void revokesExpiredGrant() {
		AccountAccessGrant grant = grant(TestFixtures.nowUtc().minusDays(1));
		stubOwnedGrant(grant);

		service.revoke(CUSTOMER_ID, grant.getGrantRef());

		assertThat(grant.getRevokedAt()).isEqualTo(TestFixtures.nowUtc());
		verify(grants).saveAndFlush(grant);
	}

	@Test
	@DisplayName("고객이 없으면 401을 반환하고 동의를 조회하지 않는다")
	void rejectsMissingCustomer() {
		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(
			() -> service.revoke(CUSTOMER_ID, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));

		verifyNoInteractions(grants);
	}

	@Test
	@DisplayName("본인 소유 동의가 없으면 404를 반환한다")
	void rejectsMissingOwnedGrant() {
		String grantRef = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(
			Optional.of(TestFixtures.customer(CUSTOMER_ID)));
		when(grants.findForRevokeByGrantRefAndCustomerId(grantRef, CUSTOMER_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.revoke(CUSTOMER_ID, grantRef)).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객도 인증된 본인 동의를 철회할 수 있다")
	void allowsUnavailableCustomerToRevoke(CustomerStatus status) {
		AccountAccessGrant grant = grant(null);

		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(
			Optional.of(TestFixtures.customer(CUSTOMER_ID, status, CustomerType.INDIVIDUAL)));
		when(grants.findForRevokeByGrantRefAndCustomerId(grant.getGrantRef(), CUSTOMER_ID)).thenReturn(
			Optional.of(grant));

		service.revoke(CUSTOMER_ID, grant.getGrantRef());

		assertThat(grant.getRevokedAt()).isEqualTo(TestFixtures.nowUtc());
		verify(grants).saveAndFlush(grant);
	}

	private void stubOwnedGrant(AccountAccessGrant grant) {
		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(
			Optional.of(TestFixtures.customer(CUSTOMER_ID)));
		when(grants.findForRevokeByGrantRefAndCustomerId(grant.getGrantRef(), CUSTOMER_ID)).thenReturn(
			Optional.of(grant));
	}

	private AccountAccessGrant grant(LocalDateTime expiresAt) {
		return new AccountAccessGrant(10L, CUSTOMER_ID, ServiceCode.FARM, 100L, Scope.ACCOUNT_VERIFY, "v1",
			TestFixtures.nowUtc().minusDays(2), expiresAt);
	}
}