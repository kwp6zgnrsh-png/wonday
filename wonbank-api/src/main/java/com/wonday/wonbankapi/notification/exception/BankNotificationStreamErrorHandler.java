package com.wonday.wonbankapi.notification.exception;

import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.notification.api.BankNotificationStreamApi;

@RestControllerAdvice(assignableTypes = BankNotificationStreamApi.class)
public class BankNotificationStreamErrorHandler {
	private static final Logger log = LoggerFactory.getLogger(BankNotificationStreamErrorHandler.class);

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 429 -> "SSE_CONNECTION_LIMIT";
			default -> "INVALID_REQUEST";
		};

		return ResponseEntity.status(exception.getStatusCode())
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(new ApiError(code, Objects.requireNonNullElse(exception.getReason(), "알림 연결을 시작하지 못했습니다.")));
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected(Exception exception) {
		log.error("SSE 알림 구독 시작 실패", exception);
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(new ApiError("INTERNAL_SERVER_ERROR", "알림 연결을 시작하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}
