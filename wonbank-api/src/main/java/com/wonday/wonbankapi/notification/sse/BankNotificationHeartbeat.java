package com.wonday.wonbankapi.notification.sse;

import java.util.Set;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.wonday.wonbankapi.notification.service.BankNotificationStreamAccessService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "wonbank.notification.sse.heartbeat-enabled", havingValue = "true", matchIfMissing = true)
public class BankNotificationHeartbeat {

	private final BankNotificationSseRegistry registry;
	private final BankNotificationStreamAccessService accessService;

	@Scheduled(scheduler = "notificationSseScheduler", initialDelayString = "${wonbank.notification.sse.heartbeat-interval-millis:15000}", fixedDelayString = "${wonbank.notification.sse.heartbeat-interval-millis:15000}")
	public void heartbeat() {
		Set<Long> connectedIds = registry.connectedCustomerIds();

		if (connectedIds.isEmpty()) {
			return;
		}

		Set<Long> activeIds;

		try {
			activeIds = accessService.findActiveCustomerIds(connectedIds);
		} catch (RuntimeException exception) {
			// 고객 상태를 확인할 수 없으면 연결을 유지하지 않는다.
			for (Long customerId : connectedIds) {
				registry.closeCustomer(customerId);
			}

			log.warn("SSE 고객 상태 확인에 실패하여 연결을 종료했습니다.", exception);

			return;
		}

		// DB 조회 트랜잭션은 이미 종료된 상태다.
		for (Long customerId : connectedIds) {
			if (!activeIds.contains(customerId)) {
				registry.closeCustomer(customerId);
			}
		}

		registry.heartbeat();
	}
}