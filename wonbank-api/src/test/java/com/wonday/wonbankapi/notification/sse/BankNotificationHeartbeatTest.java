package com.wonday.wonbankapi.notification.sse;

import static org.mockito.Mockito.*;

import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.wonbankapi.notification.service.BankNotificationStreamAccessService;

@ExtendWith(MockitoExtension.class)
@DisplayName("SSE 고객 상태 확인 및 하트비트 단위 테스트")
class BankNotificationHeartbeatTest {

	@Mock
	private BankNotificationSseRegistry registry;

	@Mock
	private BankNotificationStreamAccessService accessService;

	private BankNotificationHeartbeat heartbeat;

	@BeforeEach
	void setUp() {
		heartbeat = new BankNotificationHeartbeat(registry, accessService);
	}

	@Test
	@DisplayName("연결 고객이 없으면 DB 조회와 하트비트 전송을 생략한다")
	void skipsWorkWithoutConnections() {
		when(registry.connectedCustomerIds()).thenReturn(Set.of());

		heartbeat.heartbeat();

		verify(registry).connectedCustomerIds();
		verifyNoMoreInteractions(registry);
		verifyNoInteractions(accessService);
	}

	@Test
	@DisplayName("모든 연결 고객이 활성이면 DB 확인 후 하트비트를 전송한다")
	void sendsHeartbeatAfterCheckingActiveCustomers() {
		Set<Long> connectedIds = Set.of(1L, 2L);

		when(registry.connectedCustomerIds()).thenReturn(connectedIds);
		when(accessService.findActiveCustomerIds(connectedIds)).thenReturn(connectedIds);

		heartbeat.heartbeat();

		InOrder order = inOrder(registry, accessService);

		order.verify(registry).connectedCustomerIds();
		order.verify(accessService).findActiveCustomerIds(connectedIds);
		order.verify(registry).heartbeat();
		order.verifyNoMoreInteractions();
	}

	@Test
	@DisplayName("정지·탈퇴·삭제된 고객의 연결을 먼저 닫고 하트비트를 전송한다")
	void closesInactiveCustomerBeforeHeartbeat() {
		Set<Long> connectedIds = Set.of(1L, 2L);

		when(registry.connectedCustomerIds()).thenReturn(connectedIds);
		when(accessService.findActiveCustomerIds(connectedIds)).thenReturn(Set.of(1L));

		heartbeat.heartbeat();

		InOrder order = inOrder(registry, accessService);

		order.verify(registry).connectedCustomerIds();
		order.verify(accessService).findActiveCustomerIds(connectedIds);
		order.verify(registry).closeCustomer(2L);
		order.verify(registry).heartbeat();

		verify(registry, never()).closeCustomer(1L);
	}

	@Test
	@DisplayName("활성 고객이 한 명도 없으면 모든 연결을 닫는다")
	void closesAllInactiveCustomers() {
		Set<Long> connectedIds = Set.of(1L, 2L);

		when(registry.connectedCustomerIds()).thenReturn(connectedIds);
		when(accessService.findActiveCustomerIds(connectedIds)).thenReturn(Set.of());

		heartbeat.heartbeat();

		verify(registry).closeCustomer(1L);
		verify(registry).closeCustomer(2L);
		verify(registry).heartbeat();
	}

	@Test
	@DisplayName("고객 상태 조회가 실패하면 모든 연결을 닫고 하트비트를 전송하지 않는다")
	void closesConnectionsOnDatabaseFailure() {
		Set<Long> connectedIds = Set.of(1L, 2L);

		when(registry.connectedCustomerIds()).thenReturn(connectedIds);

		when(accessService.findActiveCustomerIds(connectedIds)).thenThrow(new IllegalStateException("테스트 고객 상태 조회 실패"));

		heartbeat.heartbeat();

		verify(registry).closeCustomer(1L);
		verify(registry).closeCustomer(2L);
		verify(registry, never()).heartbeat();
	}

	@Test
	@DisplayName("다음 주기에는 현재 연결 고객을 다시 읽고 종료된 고객은 재조회하지 않는다")
	void reloadsConnectedCustomersEveryCycle() {
		Set<Long> firstConnectedIds = Set.of(1L, 2L);
		Set<Long> nextConnectedIds = Set.of(1L);

		when(registry.connectedCustomerIds()).thenReturn(firstConnectedIds, nextConnectedIds);

		when(accessService.findActiveCustomerIds(firstConnectedIds)).thenReturn(Set.of(1L));

		when(accessService.findActiveCustomerIds(nextConnectedIds)).thenReturn(Set.of(1L));

		heartbeat.heartbeat();
		heartbeat.heartbeat();

		verify(registry, times(2)).connectedCustomerIds();
		verify(accessService).findActiveCustomerIds(firstConnectedIds);
		verify(accessService).findActiveCustomerIds(nextConnectedIds);
		verify(registry, times(1)).closeCustomer(2L);
		verify(registry, never()).closeCustomer(1L);
		verify(registry, times(2)).heartbeat();
	}
}