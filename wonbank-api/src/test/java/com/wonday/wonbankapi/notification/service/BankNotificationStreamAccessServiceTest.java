package com.wonday.wonbankapi.notification.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("SSE 연결 고객 상태 조회 서비스 단위 테스트")
class BankNotificationStreamAccessServiceTest {

	@Mock
	private BankCustomerRepository customers;

	private BankNotificationStreamAccessService service;

	@BeforeEach
	void setUp() {
		service = new BankNotificationStreamAccessService(customers);
	}

	@Test
	@DisplayName("활성 고객만 반환하고 정지·탈퇴·삭제 고객은 제외한다")
	void returnsOnlyActiveCustomers() {
		Set<Long> requestedIds = Set.of(1L, 2L, 3L, 4L);

		BankCustomer active = customer(1L, CustomerStatus.ACTIVE);
		BankCustomer suspended = customer(2L, CustomerStatus.SUSPENDED);
		BankCustomer closed = customer(3L, CustomerStatus.CLOSED);

		// 4번 고객은 DB에서 삭제되어 조회 결과에 포함되지 않는다.
		when(customers.findAllById(requestedIds)).thenReturn(List.of(active, suspended, closed));

		Set<Long> result = service.findActiveCustomerIds(requestedIds);

		assertThat(result).containsExactly(1L);

		verify(customers).findAllById(requestedIds);
		verifyNoMoreInteractions(customers);
	}

	@Test
	@DisplayName("조회 대상이 없으면 DB를 조회하지 않는다")
	void skipsDatabaseForEmptyCustomerIds() {
		Set<Long> result = service.findActiveCustomerIds(Set.of());

		assertThat(result).isEmpty();
		verifyNoInteractions(customers);
	}

	@Test
	@DisplayName("요청한 고객이 모두 삭제됐으면 빈 결과를 반환한다")
	void returnsEmptyWhenAllCustomersAreMissing() {
		Set<Long> requestedIds = Set.of(1L, 2L);

		when(customers.findAllById(requestedIds)).thenReturn(List.of());

		Set<Long> result = service.findActiveCustomerIds(requestedIds);

		assertThat(result).isEmpty();
	}

	@Test
	@DisplayName("여러 활성 고객이 있으면 모든 활성 고객 ID를 반환한다")
	void returnsAllActiveCustomerIds() {
		Set<Long> requestedIds = Set.of(1L, 2L);

		when(customers.findAllById(requestedIds)).thenReturn(
			List.of(customer(1L, CustomerStatus.ACTIVE), customer(2L, CustomerStatus.ACTIVE)));

		Set<Long> result = service.findActiveCustomerIds(requestedIds);

		assertThat(result).containsExactlyInAnyOrder(1L, 2L);
	}

	@Test
	@DisplayName("DB 조회 실패를 숨기지 않고 하트비트 호출부로 전달한다")
	void propagatesDatabaseFailure() {
		Set<Long> requestedIds = Set.of(1L);

		IllegalStateException failure = new IllegalStateException("테스트 고객 상태 조회 실패");

		when(customers.findAllById(requestedIds)).thenThrow(failure);

		assertThatThrownBy(() -> service.findActiveCustomerIds(requestedIds)).isSameAs(failure);
	}

	@Test
	@DisplayName("조회 대상이 null이면 DB 조회 전에 거절한다")
	void rejectsNullCustomerIds() {
		assertThatThrownBy(() -> service.findActiveCustomerIds(null)).isInstanceOf(NullPointerException.class);

		verifyNoInteractions(customers);
	}

	private BankCustomer customer(long id, CustomerStatus status) {
		return TestFixtures.customer(id, status, CustomerType.INDIVIDUAL);
	}
}