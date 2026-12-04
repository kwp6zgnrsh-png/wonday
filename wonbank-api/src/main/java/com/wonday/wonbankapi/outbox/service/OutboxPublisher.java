package com.wonday.wonbankapi.outbox.service;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.notification.service.BankNotificationCreationService;
import com.wonday.wonbankapi.notification.sse.BankNotificationSsePublisher;
import com.wonday.wonbankapi.outbox.client.OutboxCallbackClient;
import com.wonday.wonbankapi.outbox.dto.ClaimedOutboxEvent;
import com.wonday.wonbankapi.outbox.exception.OutboxDeliveryException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class OutboxPublisher {

	private final OutboxLeaseService leaseService;
	private final BankNotificationCreationService notificationService;
	private final BankNotificationSsePublisher ssePublisher;
	private final OutboxCallbackClient callbackClient;

	@Transactional(propagation = Propagation.NEVER)
	public boolean publishNext() {
		Optional<ClaimedOutboxEvent> candidate = leaseService.claimNext();

		if (candidate.isEmpty()) {
			return false;
		}

		ClaimedOutboxEvent claimed = candidate.get();

		try {
			// 메서드가 정상 반환되면 알림 저장 트랜잭션도 커밋된 상태다.
			notificationService.createForEvent(claimed.eventId());

			enqueueSse(claimed);

			// WONBANK 내부 거래는 클라이언트에서 외부 전송을 생략한다.
			callbackClient.deliver(claimed);

			boolean published = leaseService.markPublished(claimed);

			if (!published) {
				log.warn("작업 소유권이 없어 outbox 완료를 반영하지 않았습니다. eventId={}", claimed.eventId());
			}
		} catch (OutboxDeliveryException exception) {
			scheduleRetry(claimed, exception.getErrorCode());

			log.warn("외부 이벤트 통지에 실패했습니다. eventId={}, code={}", claimed.eventId(), exception.getErrorCode());
		} catch (RuntimeException exception) {
			scheduleRetry(claimed, "OUTBOX_PROCESSING_FAILED");

			log.warn("outbox 처리에 실패했습니다. eventId={}", claimed.eventId(), exception);
		}

		// true는 처리 대상을 한 건 선점했다는 의미다.
		return true;
	}

	private void enqueueSse(ClaimedOutboxEvent claimed) {
		try {
			ssePublisher.publishForEvent(claimed.eventId());
		} catch (RuntimeException exception) {
			// SSE 문제로 농업·보험 서버 통지까지 중단하지 않는다.
			log.warn("SSE 전송 작업 등록에 실패했습니다. eventId={}", claimed.eventId(), exception);
		}
	}

	private void scheduleRetry(ClaimedOutboxEvent claimed, String errorCode) {
		try {
			boolean scheduled = leaseService.markRetryable(claimed, errorCode);

			if (!scheduled) {
				log.warn("작업 소유권이 없어 재시도를 예약하지 않았습니다. eventId={}", claimed.eventId());
			}
		} catch (RuntimeException exception) {
			// 재시도 상태 저장도 실패하면 처리 기한 만료 후 재선점한다.
			log.warn("재시도 상태 저장에 실패했습니다. eventId={}", claimed.eventId(), exception);
		}
	}
}