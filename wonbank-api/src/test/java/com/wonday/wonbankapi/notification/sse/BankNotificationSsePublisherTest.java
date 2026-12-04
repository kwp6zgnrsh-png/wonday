package com.wonday.wonbankapi.notification.sse;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;

import com.wonday.wonbankapi.notification.dto.BankNotificationDelivery;
import com.wonday.wonbankapi.notification.dto.BankNotificationSignal;
import com.wonday.wonbankapi.notification.service.BankNotificationDeliveryQueryService;

@ExtendWith(MockitoExtension.class)
@DisplayName("은행 알림 SSE 비동기 전송 작업 단위 테스트")
class BankNotificationSsePublisherTest {

	private static final Long EVENT_ID = 400L;

	private static final String FIRST_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String SECOND_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	@Mock
	private BankNotificationDeliveryQueryService queryService;

	@Mock
	private BankNotificationSseRegistry registry;

	@Mock
	private TaskExecutor executor;

	private BankNotificationSsePublisher publisher;

	@BeforeEach
	void setUp() {
		publisher = new BankNotificationSsePublisher(queryService, registry, executor);
	}

	@Test
	@DisplayName("호출 시 작업만 등록하고 실제 실행 전에는 DB 조회와 SSE 전송을 하지 않는다")
	void defersQueryAndSendingUntilTaskRuns() {
		Runnable task = enqueueTask();

		verifyNoInteractions(queryService, registry);

		when(queryService.findForEvent(EVENT_ID)).thenReturn(List.of(new BankNotificationDelivery(10L, FIRST_REF)));

		task.run();

		InOrder order = inOrder(queryService, registry);

		order.verify(queryService).findForEvent(EVENT_ID);
		order.verify(registry).sendNotification(10L, new BankNotificationSignal(FIRST_REF));
		order.verifyNoMoreInteractions();
	}

	@Test
	@DisplayName("각 대상 고객에게 해당 알림 참조값만 전달한다")
	void sendsEachNotificationToItsCustomer() {
		when(queryService.findForEvent(EVENT_ID)).thenReturn(
			List.of(new BankNotificationDelivery(10L, FIRST_REF), new BankNotificationDelivery(20L, SECOND_REF)));

		enqueueTask().run();

		verify(registry).sendNotification(10L, new BankNotificationSignal(FIRST_REF));

		verify(registry).sendNotification(20L, new BankNotificationSignal(SECOND_REF));

		verifyNoMoreInteractions(registry);
	}

	@Test
	@DisplayName("전송 대상이 없으면 SSE 연결 관리자를 호출하지 않는다")
	void skipsSendingWithoutTargets() {
		when(queryService.findForEvent(EVENT_ID)).thenReturn(List.of());

		enqueueTask().run();

		verify(queryService).findForEvent(EVENT_ID);
		verifyNoInteractions(registry);
	}

	@Test
	@DisplayName("전송 대상 조회 실패는 작업 밖으로 전파하지 않는다")
	void containsQueryFailure() {
		when(queryService.findForEvent(EVENT_ID)).thenThrow(new IllegalStateException("테스트 전송 대상 조회 실패"));

		Runnable task = enqueueTask();

		assertThatCode(task::run).doesNotThrowAnyException();

		verifyNoInteractions(registry);
	}

	@Test
	@DisplayName("첫 고객 전송이 실패해도 다음 고객에게 계속 전달한다")
	void continuesAfterOneCustomerFails() {
		when(queryService.findForEvent(EVENT_ID)).thenReturn(
			List.of(new BankNotificationDelivery(10L, FIRST_REF), new BankNotificationDelivery(20L, SECOND_REF)));

		doThrow(new IllegalStateException("테스트 첫 고객 전송 실패")).when(registry)
			.sendNotification(10L, new BankNotificationSignal(FIRST_REF));

		Runnable task = enqueueTask();

		assertThatCode(task::run).doesNotThrowAnyException();

		verify(registry).sendNotification(10L, new BankNotificationSignal(FIRST_REF));

		verify(registry).sendNotification(20L, new BankNotificationSignal(SECOND_REF));
	}

	@Test
	@DisplayName("한 알림 참조값이 잘못됐어도 다른 정상 알림은 전달한다")
	void continuesAfterMalformedNotificationReference() {
		when(queryService.findForEvent(EVENT_ID)).thenReturn(
			List.of(new BankNotificationDelivery(10L, "invalid-reference"),
				new BankNotificationDelivery(20L, SECOND_REF)));

		Runnable task = enqueueTask();

		assertThatCode(task::run).doesNotThrowAnyException();

		verify(registry, never()).sendNotification(eq(10L), any());

		verify(registry).sendNotification(20L, new BankNotificationSignal(SECOND_REF));
	}

	@Test
	@DisplayName("실행기가 작업을 거절해도 호출부로 예외를 전달하지 않는다")
	void containsExecutorRejection() {
		doThrow(new TaskRejectedException("테스트 실행 큐 초과")).when(executor).execute(any(Runnable.class));

		assertThatCode(() -> publisher.publishForEvent(EVENT_ID)).doesNotThrowAnyException();

		verifyNoInteractions(queryService, registry);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("잘못된 이벤트 ID는 작업 등록 전에 거절한다")
	void rejectsInvalidEventId(Long eventId) {
		assertThatThrownBy(() -> publisher.publishForEvent(eventId)).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(executor, queryService, registry);
	}

	private Runnable enqueueTask() {
		ArgumentCaptor<Runnable> taskCaptor = ArgumentCaptor.forClass(Runnable.class);

		publisher.publishForEvent(EVENT_ID);

		verify(executor).execute(taskCaptor.capture());

		return taskCaptor.getValue();
	}
}