package com.wonday.wonbankapi.accountgrant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.AccountRefView;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantResponse;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
class AccountGrantQueryServiceTest {

	private static final Long CUSTOMER_ID = 1L;

	private static final String ACCOUNT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String OTHER_ACCOUNT_REF = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private AccountAccessGrantRepository grants;

	@Mock
	private BankAccountRepository accounts;

	@InjectMocks
	private AccountGrantQueryService service;

	@Test
	@DisplayName("동의가 없으면 빈 목록을 반환한다")
	void returnsEmptyList() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.of(TestFixtures.customer(CUSTOMER_ID)));
		when(grants.findByCustomerIdOrderByIdDesc(CUSTOMER_ID)).thenReturn(List.of());

		List<AccountGrantResponse> result = service.findMyGrants(CUSTOMER_ID);

		assertThat(result).isEmpty();
		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("만료·철회 이력을 포함하고 조회 순서와 계좌 참조값을 유지한다")
	void includesHistoryAndPreservesOrder() {
		LocalDateTime nowUtc = TestFixtures.nowUtc();

		AccountAccessGrant active = grant(100L, null);
		AccountAccessGrant expired = grant(200L, nowUtc.minusDays(1));
		AccountAccessGrant revoked = grant(100L, null);
		revoked.revoke(nowUtc.minusHours(1));

		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.of(TestFixtures.customer(CUSTOMER_ID)));
		when(grants.findByCustomerIdOrderByIdDesc(CUSTOMER_ID)).thenReturn(List.of(revoked, expired, active));

		// 같은 계좌 ID는 한 번만 조회하고, 계좌 조회 결과 순서에는 의존하지 않는다.
		when(accounts.findByCustomerIdAndIdIn(CUSTOMER_ID, List.of(100L, 200L))).thenReturn(
			List.of(new AccountRefRow(200L, OTHER_ACCOUNT_REF), new AccountRefRow(100L, ACCOUNT_REF)));

		List<AccountGrantResponse> result = service.findMyGrants(CUSTOMER_ID);

		assertThat(result).extracting(AccountGrantResponse::grantRef)
			.containsExactly(revoked.getGrantRef(), expired.getGrantRef(), active.getGrantRef());

		assertThat(result).extracting(AccountGrantResponse::accountRef)
			.containsExactly(ACCOUNT_REF, OTHER_ACCOUNT_REF, ACCOUNT_REF);

		assertThat(result.get(0).revokedAt()).isEqualTo(
			nowUtc.minusHours(1).atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));

		assertThat(result.get(1).expiresAt()).isEqualTo(
			nowUtc.minusDays(1).atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));

		assertThat(result.get(2).revokedAt()).isNull();
		assertThat(result.get(2).expiresAt()).isNull();
	}

	@Test
	@DisplayName("고객이 없으면 401을 반환한다")
	void rejectsMissingCustomer() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.findMyGrants(CUSTOMER_ID)).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));

		verifyNoInteractions(grants, accounts);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객은 목록 조회 시 403을 반환한다")
	void rejectsUnavailableCustomer(CustomerStatus status) {
		when(customers.findById(CUSTOMER_ID)).thenReturn(
			Optional.of(TestFixtures.customer(CUSTOMER_ID, status, CustomerType.INDIVIDUAL)));

		assertThatThrownBy(() -> service.findMyGrants(CUSTOMER_ID)).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

		verifyNoInteractions(grants, accounts);
	}

	@Test
	@DisplayName("동의에 연결된 본인 계좌가 없으면 불완전한 응답을 반환하지 않는다")
	void rejectsMissingOwnedAccount() {
		AccountAccessGrant grant = grant(100L, null);

		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.of(TestFixtures.customer(CUSTOMER_ID)));
		when(grants.findByCustomerIdOrderByIdDesc(CUSTOMER_ID)).thenReturn(List.of(grant));
		when(accounts.findByCustomerIdAndIdIn(CUSTOMER_ID, List.of(100L))).thenReturn(List.of());

		assertThatThrownBy(() -> service.findMyGrants(CUSTOMER_ID)).isInstanceOf(IllegalStateException.class);
	}

	private AccountAccessGrant grant(Long accountId, LocalDateTime expiresAt) {
		return new AccountAccessGrant(10L, CUSTOMER_ID, ServiceCode.FARM, accountId, Scope.ACCOUNT_VERIFY, "v1",
			TestFixtures.nowUtc().minusDays(2), expiresAt);
	}

	private record AccountRefRow(Long id, String accountRef) implements AccountRefView {

		@Override
		public Long getId() {
			return id;
		}

		@Override
		public String getAccountRef() {
			return accountRef;
		}
	}
}