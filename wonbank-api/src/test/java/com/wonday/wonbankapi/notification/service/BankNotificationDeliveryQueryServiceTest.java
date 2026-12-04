package com.wonday.wonbankapi.notification.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.notification.dto.BankNotificationDelivery;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("SSE 알림 전송 대상 조회 서비스 단위 테스트")
class BankNotificationDeliveryQueryServiceTest {

	private static final Long EVENT_ID = 400L;

	@Mock
	private BankNotificationRepository notifications;

	private BankNotificationDeliveryQueryService service;

	@BeforeEach
	void setUp() {
		service = new BankNotificationDeliveryQueryService(notifications);
	}

	@Test
	@DisplayName("이벤트 ID와 활성 고객 조건으로 전송 대상을 조회한다")
	void queriesActiveCustomersForEvent() {
		List<BankNotificationDelivery> targets = List.of(
			new BankNotificationDelivery(10L, "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"),
			new BankNotificationDelivery(20L, "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff"));

		when(notifications.findDeliveryTargets(EVENT_ID, CustomerStatus.ACTIVE)).thenReturn(targets);

		List<BankNotificationDelivery> result = service.findForEvent(EVENT_ID);

		assertThat(result).containsExactlyElementsOf(targets);

		verify(notifications).findDeliveryTargets(EVENT_ID, CustomerStatus.ACTIVE);
		verifyNoMoreInteractions(notifications);
	}

	@Test
	@DisplayName("전송 대상이 없으면 빈 목록을 반환한다")
	void returnsEmptyWhenNoTargetsExist() {
		when(notifications.findDeliveryTargets(EVENT_ID, CustomerStatus.ACTIVE)).thenReturn(List.of());

		assertThat(service.findForEvent(EVENT_ID)).isEmpty();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("이벤트 ID가 없거나 0 이하이면 DB 조회 전에 거절한다")
	void rejectsInvalidEventId(Long eventId) {
		assertThatThrownBy(() -> service.findForEvent(eventId)).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(notifications);
	}

	@Test
	@DisplayName("전송 대상 조회 실패를 호출부에 전달한다")
	void propagatesQueryFailure() {
		IllegalStateException failure = new IllegalStateException("테스트 전송 대상 조회 실패");

		when(notifications.findDeliveryTargets(EVENT_ID, CustomerStatus.ACTIVE)).thenThrow(failure);

		assertThatThrownBy(() -> service.findForEvent(EVENT_ID)).isSameAs(failure);
	}
}