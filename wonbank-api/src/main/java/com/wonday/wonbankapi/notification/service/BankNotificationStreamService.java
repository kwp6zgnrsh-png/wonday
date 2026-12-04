package com.wonday.wonbankapi.notification.service;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.wonday.wonbankapi.customer.service.CustomerQueryService;
import com.wonday.wonbankapi.notification.sse.BankNotificationSseRegistry;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class BankNotificationStreamService {

	private final CustomerQueryService customerQueryService;
	private final BankNotificationSseRegistry registry;

	@Transactional(propagation = Propagation.NEVER)
	public SseEmitter subscribe(@Nullable Long customerId, @Nullable HttpSession session) {
		if (customerId == null || customerId <= 0 || session == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요.");
		}

		// 이 메서드의 조회 트랜잭션이 끝난 후 SSE 연결을 연다.
		customerQueryService.me(customerId);

		// 세션의 실제 인증 고객과 customerId가 일치하는지도 확인한다.
		return registry.open(customerId, session);
	}
}