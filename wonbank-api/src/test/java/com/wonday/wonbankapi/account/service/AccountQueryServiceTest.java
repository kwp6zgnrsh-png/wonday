package com.wonday.wonbankapi.account.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.dto.AccountSummaryResponse;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("본인 계좌 목록 조회 서비스 단위 테스트")
class AccountQueryServiceTest {

	@Mock private BankAccountRepository accounts;
	@Mock private BankCustomerRepository customers;

	@Test
	@DisplayName("인증된 고객 ID로 계좌를 조회하고 마지막 4자리만 노출한다")
	void returnsMaskedAccountsForCustomer() {
		when(customers.findById(1L)).thenReturn(Optional.of(TestFixtures.customer(1L)));
		when(accounts.findAllByCustomerIdOrderByIdDesc(1L)).thenReturn(List.of(TestFixtures.account(1L)));
		List<AccountSummaryResponse> response = service().findMyAccounts(1L);
		assertThat(response).singleElement().satisfies(account -> {
			assertThat(account.maskedAccountNumber()).isEqualTo("****-***-**6789");
			assertThat(account.balance()).isZero();
		});
		verify(accounts).findAllByCustomerIdOrderByIdDesc(1L);
	}

	@Test
	@DisplayName("계좌가 없는 고객에게 빈 목록을 반환한다")
	void returnsEmptyList() {
		when(customers.findById(1L)).thenReturn(Optional.of(TestFixtures.customer(1L)));
		when(accounts.findAllByCustomerIdOrderByIdDesc(1L)).thenReturn(List.of());
		assertThat(service().findMyAccounts(1L)).isEmpty();
	}

	@Test
	@DisplayName("존재하지 않는 고객은 계좌 목록을 조회하지 않고 401로 거부한다")
	void rejectsMissingCustomer() {
		when(customers.findById(1L)).thenReturn(Optional.empty());
		assertRejected(HttpStatus.UNAUTHORIZED);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴 고객은 계좌 목록을 조회할 수 없다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		when(customers.findById(1L)).thenReturn(Optional.of(TestFixtures.customer(1L, status, CustomerType.INDIVIDUAL)));
		assertRejected(HttpStatus.FORBIDDEN);
	}

	private AccountQueryService service() {
		return new AccountQueryService(accounts, customers);
	}

	private void assertRejected(HttpStatus expectedStatus) {
		assertThatThrownBy(() -> service().findMyAccounts(1L)).isInstanceOfSatisfying(ResponseStatusException.class,
			error -> assertThat(error.getStatusCode()).isEqualTo(expectedStatus));
		verifyNoInteractions(accounts);
	}
}
