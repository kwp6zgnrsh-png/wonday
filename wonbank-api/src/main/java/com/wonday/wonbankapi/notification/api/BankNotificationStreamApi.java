package com.wonday.wonbankapi.notification.api;

import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.notification.service.BankNotificationStreamService;
import com.wonday.wonbankapi.notification.exception.BankNotificationStreamExceptionResolver;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class BankNotificationStreamApi {

	private final BankNotificationStreamService service;

	@GetMapping(value = "/api/notifications/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public ResponseEntity<SseEmitter> subscribe(@AuthenticationPrincipal @Nullable CustomerPrincipal principal,
		HttpServletRequest request) {
		SseEmitter emitter = service.subscribe(principal == null ? null : principal.getCustomerId(),
			request.getSession(false));
		request.setAttribute(BankNotificationStreamExceptionResolver.STREAM_STARTED_ATTRIBUTE, Boolean.TRUE);

		return ResponseEntity.ok()
			.contentType(MediaType.TEXT_EVENT_STREAM)
			.cacheControl(CacheControl.noStore())
			.header("X-Accel-Buffering", "no")
			.body(emitter);
	}
}
