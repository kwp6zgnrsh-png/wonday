package com.wonday.wonbankapi.outbox.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.wonbankapi.notification.service.BankNotificationCreationService;
import com.wonday.wonbankapi.notification.sse.BankNotificationSsePublisher;
import com.wonday.wonbankapi.outbox.client.OutboxCallbackClient;
import com.wonday.wonbankapi.outbox.dto.ClaimedOutboxEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.exception.OutboxDeliveryException;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("outbox 발행 처리 서비스 단위 테스트")
class OutboxPublisherTest {

	private static final Long EVENT_ID = 400L;

	private static final String EVENT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String LOCK_TOKEN = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	@Mock
	private OutboxLeaseService leaseService;

	@Mock
	private BankNotificationCreationService notificationService;

	@Mock
	private BankNotificationSsePublisher ssePublisher;

	@Mock
	private OutboxCallbackClient callbackClient;

	private OutboxPublisher publisher;
	private ClaimedOutboxEvent claimed;

	@BeforeEach
	void setUp() {
		publisher = new OutboxPublisher(leaseService, notificationService, ssePublisher, callbackClient);

		claimed = new ClaimedOutboxEvent(EVENT_ID, EVENT_REF, 300L, OutboxEvent.TRANSACTION_SUCCEEDED, "{}", LOCK_TOKEN,
			1, TestFixtures.nowUtc(), TestFixtures.nowUtc().plusSeconds(60));
	}

	@Test
	@DisplayName("처리 대상이 없으면 false를 반환하고 알림과 전송을 시작하지 않는다")
	void skipsWhenNoEventIsClaimed() {
		when(leaseService.claimNext()).thenReturn(Optional.empty());

		assertThat(publisher.publishNext()).isFalse();

		verify(leaseService).claimNext();
		verifyNoMoreInteractions(leaseService);
		verifyNoInteractions(notificationService, ssePublisher, callbackClient);
	}

	@Test
	@DisplayName("선점·알림 저장·SSE 등록·외부 통지·완료 순서로 처리한다")
	void publishesInExpectedOrder() {
		stubClaim();

		when(notificationService.createForEvent(EVENT_ID)).thenReturn(2);
		when(leaseService.markPublished(claimed)).thenReturn(true);

		assertThat(publisher.publishNext()).isTrue();

		InOrder order = inOrder(leaseService, notificationService, ssePublisher, callbackClient);

		order.verify(leaseService).claimNext();
		order.verify(notificationService).createForEvent(EVENT_ID);
		order.verify(ssePublisher).publishForEvent(EVENT_ID);
		order.verify(callbackClient).deliver(same(claimed));
		order.verify(leaseService).markPublished(same(claimed));
		order.verifyNoMoreInteractions();
	}

	@Test
	@DisplayName("알림이 이미 존재해 새로 생성한 수가 0이어도 전송과 완료 처리를 계속한다")
	void continuesWhenNotificationsAlreadyExist() {
		stubClaim();

		when(notificationService.createForEvent(EVENT_ID)).thenReturn(0);
		when(leaseService.markPublished(claimed)).thenReturn(true);

		assertThat(publisher.publishNext()).isTrue();

		verify(ssePublisher).publishForEvent(EVENT_ID);
		verify(callbackClient).deliver(same(claimed));
		verify(leaseService).markPublished(same(claimed));

		verify(leaseService, never()).markRetryable(any(), anyString());
	}

	@Test
	@DisplayName("알림 저장 실패 시 SSE와 외부 통지를 생략하고 재시도를 예약한다")
	void retriesWhenNotificationCreationFails() {
		stubClaim();

		when(notificationService.createForEvent(EVENT_ID)).thenThrow(new IllegalStateException("테스트 알림 저장 실패"));

		when(leaseService.markRetryable(claimed, "OUTBOX_PROCESSING_FAILED")).thenReturn(true);

		assertThat(publisher.publishNext()).isTrue();

		verify(leaseService).markRetryable(same(claimed), eq("OUTBOX_PROCESSING_FAILED"));

		verify(leaseService, never()).markPublished(any());
		verifyNoInteractions(ssePublisher, callbackClient);
	}

	@Test
	@DisplayName("SSE 작업 등록이 실패해도 외부 통지와 완료 처리를 계속한다")
	void sseFailureDoesNotBlockCallback() {
		stubClaim();

		doThrow(new IllegalStateException("테스트 SSE 작업 등록 실패")).when(ssePublisher).publishForEvent(EVENT_ID);

		when(leaseService.markPublished(claimed)).thenReturn(true);

		assertThat(publisher.publishNext()).isTrue();

		InOrder order = inOrder(notificationService, ssePublisher, callbackClient, leaseService);

		order.verify(notificationService).createForEvent(EVENT_ID);
		order.verify(ssePublisher).publishForEvent(EVENT_ID);
		order.verify(callbackClient).deliver(same(claimed));
		order.verify(leaseService).markPublished(same(claimed));

		verify(leaseService, never()).markRetryable(any(), anyString());
	}

	@ParameterizedTest
	@ValueSource(strings = {"CALLBACK_TIMEOUT", "CALLBACK_HTTP_503", "CALLBACK_NOT_CONFIGURED", "INVALID_EVENT_PAYLOAD",
		"CALLBACK_INTERRUPTED"})
	@DisplayName("외부 통지 실패 코드를 유지해서 재시도를 예약하고 완료 처리하지 않는다")
	void retriesUsingDeliveryErrorCode(String errorCode) {
		stubClaim();

		doThrow(new OutboxDeliveryException(errorCode, "테스트 외부 통지 실패")).when(callbackClient).deliver(claimed);

		when(leaseService.markRetryable(claimed, errorCode)).thenReturn(true);

		assertThat(publisher.publishNext()).isTrue();

		InOrder order = inOrder(notificationService, ssePublisher, callbackClient, leaseService);

		order.verify(notificationService).createForEvent(EVENT_ID);
		order.verify(ssePublisher).publishForEvent(EVENT_ID);
		order.verify(callbackClient).deliver(same(claimed));
		order.verify(leaseService).markRetryable(same(claimed), eq(errorCode));

		verify(leaseService, never()).markPublished(any());
	}

	@Test
	@DisplayName("외부 통지의 예상하지 못한 오류도 일반 처리 실패로 재시도한다")
	void retriesUnexpectedCallbackFailure() {
		stubClaim();

		doThrow(new IllegalStateException("테스트 예상하지 못한 통지 오류")).when(callbackClient).deliver(claimed);

		when(leaseService.markRetryable(claimed, "OUTBOX_PROCESSING_FAILED")).thenReturn(true);

		assertThat(publisher.publishNext()).isTrue();

		verify(leaseService).markRetryable(claimed, "OUTBOX_PROCESSING_FAILED");

		verify(leaseService, never()).markPublished(any());
	}

	@Test
	@DisplayName("작업 소유권을 잃어 완료 UPDATE가 거절되면 이전 토큰으로 재시도를 덮어쓰지 않는다")
	void doesNotRetryWhenPublicationOwnershipWasLost() {
		stubClaim();

		when(leaseService.markPublished(claimed)).thenReturn(false);

		assertThat(publisher.publishNext()).isTrue();

		verify(callbackClient).deliver(claimed);
		verify(leaseService).markPublished(claimed);

		verify(leaseService, never()).markRetryable(any(), anyString());
	}

	@Test
	@DisplayName("외부 통지 후 완료 상태 저장이 실패하면 재시도를 예약한다")
	void retriesWhenPublicationUpdateFails() {
		stubClaim();

		when(leaseService.markPublished(claimed)).thenThrow(new IllegalStateException("테스트 완료 상태 저장 실패"));

		when(leaseService.markRetryable(claimed, "OUTBOX_PROCESSING_FAILED")).thenReturn(true);

		assertThat(publisher.publishNext()).isTrue();

		InOrder order = inOrder(callbackClient, leaseService);

		order.verify(callbackClient).deliver(claimed);
		order.verify(leaseService).markPublished(claimed);
		order.verify(leaseService).markRetryable(claimed, "OUTBOX_PROCESSING_FAILED");
	}

	@Test
	@DisplayName("소유권을 잃어 재시도 예약이 거절돼도 추가 상태 변경을 하지 않는다")
	void stopsWhenRetryOwnershipWasLost() {
		stubClaim();

		doThrow(new OutboxDeliveryException("CALLBACK_TIMEOUT", "테스트 통지 타임아웃")).when(callbackClient).deliver(claimed);

		when(leaseService.markRetryable(claimed, "CALLBACK_TIMEOUT")).thenReturn(false);

		assertThat(publisher.publishNext()).isTrue();

		verify(leaseService).markRetryable(claimed, "CALLBACK_TIMEOUT");
		verify(leaseService, never()).markPublished(any());
	}

	@Test
	@DisplayName("재시도 상태 저장도 실패하면 예외를 전파하지 않고 만료 후 복구에 맡긴다")
	void containsRetryUpdateFailure() {
		stubClaim();

		doThrow(new OutboxDeliveryException("CALLBACK_TIMEOUT", "테스트 통지 타임아웃")).when(callbackClient).deliver(claimed);

		when(leaseService.markRetryable(claimed, "CALLBACK_TIMEOUT")).thenThrow(
			new IllegalStateException("테스트 재시도 저장 실패"));

		assertThat(publisher.publishNext()).isTrue();

		verify(leaseService).markRetryable(claimed, "CALLBACK_TIMEOUT");
		verify(leaseService, never()).markPublished(any());
	}

	@Test
	@DisplayName("선점 자체가 실패하면 전송을 시작하지 않고 호출부로 오류를 전달한다")
	void propagatesClaimFailure() {
		IllegalStateException failure = new IllegalStateException("테스트 선점 실패");

		when(leaseService.claimNext()).thenThrow(failure);

		assertThatThrownBy(publisher::publishNext).isSameAs(failure);

		verifyNoInteractions(notificationService, ssePublisher, callbackClient);
	}

	private void stubClaim() {
		when(leaseService.claimNext()).thenReturn(Optional.of(claimed));
	}
}