package com.wonday.wonbankapi.customer.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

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

import com.wonday.wonbankapi.customer.dto.CustomerMeResponse;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("고객 본인 조회 서비스 단위 테스트")
class CustomerQueryServiceTest {

	@Mock
	private BankCustomerRepository customers;

	@Test
	@DisplayName("인증된 고객 ID로 최신 고객 정보를 조회한다")
	void returnsCurrentCustomer() {
		when(customers.findById(1L)).thenReturn(Optional.of(TestFixtures.customer(1L)));
		CustomerMeResponse response = new CustomerQueryService(customers).me(1L);
		assertThat(response.loginId()).isEqualTo("user1");
		assertThat(response.phone()).isEqualTo("01012345678");
	}

	@Test
	@DisplayName("세션의 고객이 DB에 없으면 401을 반환한다")
	void rejectsMissingCustomer() {
		when(customers.findById(1L)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> new CustomerQueryService(customers).me(1L))
			.isInstanceOfSatisfying(ResponseStatusException.class,
				error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴 고객은 본인 정보를 조회할 수 없다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		when(customers.findById(1L)).thenReturn(Optional.of(TestFixtures.customer(1L, status, CustomerType.INDIVIDUAL)));
		assertThatThrownBy(() -> new CustomerQueryService(customers).me(1L))
			.isInstanceOfSatisfying(ResponseStatusException.class,
				error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
	}
}
