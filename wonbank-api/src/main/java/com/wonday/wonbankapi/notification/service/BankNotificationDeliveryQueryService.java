package com.wonday.wonbankapi.notification.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.notification.dto.BankNotificationDelivery;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class BankNotificationDeliveryQueryService {

	private final BankNotificationRepository notifications;

	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public List<BankNotificationDelivery> findForEvent(Long eventId) {
		if (eventId == null || eventId <= 0) {
			throw new IllegalArgumentException("유효한 이벤트 ID가 필요합니다.");
		}

		return List.copyOf(notifications.findDeliveryTargets(eventId, CustomerStatus.ACTIVE));
	}
}