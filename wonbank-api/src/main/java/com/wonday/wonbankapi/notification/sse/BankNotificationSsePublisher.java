package com.wonday.wonbankapi.notification.sse;

import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.notification.dto.BankNotificationDelivery;
import com.wonday.wonbankapi.notification.dto.BankNotificationSignal;
import com.wonday.wonbankapi.notification.service.BankNotificationDeliveryQueryService;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class BankNotificationSsePublisher {

	private final BankNotificationDeliveryQueryService queryService;
	private final BankNotificationSseRegistry registry;
	private final TaskExecutor executor;

	public BankNotificationSsePublisher(BankNotificationDeliveryQueryService queryService,
		BankNotificationSseRegistry registry, @Qualifier("notificationSseExecutor") TaskExecutor executor) {
		this.queryService = queryService;
		this.registry = registry;
		this.executor = executor;
	}

	@Transactional(propagation = Propagation.NEVER)
	public void publishForEvent(Long eventId) {
		if (eventId == null || eventId <= 0) {
			throw new IllegalArgumentException("유효한 이벤트 ID가 필요합니다.");
		}

		try {
			executor.execute(() -> deliver(eventId));
		} catch (TaskRejectedException exception) {
			log.warn("SSE 전송 작업을 등록하지 못했습니다. eventId={}", eventId, exception);
		}
	}

	private void deliver(Long eventId) {
		List<BankNotificationDelivery> targets;

		try {
			// 조회 트랜잭션이 종료된 후 아래 SSE 전송을 수행한다.
			targets = queryService.findForEvent(eventId);
		} catch (RuntimeException exception) {
			log.warn("SSE 전송 대상 조회에 실패했습니다. eventId={}", eventId, exception);
			return;
		}

		for (BankNotificationDelivery target : targets) {
			try {
				registry.sendNotification(target.customerId(), new BankNotificationSignal(target.notificationRef()));
			} catch (RuntimeException exception) {
				// 한 고객의 전송 오류가 다른 고객의 전송을 막지 않는다.
				log.warn("SSE 알림 전송에 실패했습니다. eventId={}, customerId={}", eventId, target.customerId(), exception);
			}
		}
	}
}