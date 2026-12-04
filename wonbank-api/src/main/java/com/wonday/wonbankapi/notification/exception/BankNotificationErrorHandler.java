package com.wonday.wonbankapi.notification.exception;

import java.util.Objects;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.notification.api.BankNotificationApi;

@RestControllerAdvice(assignableTypes = BankNotificationApi.class)
public class BankNotificationErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 400 -> "INVALID_REQUEST";
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 404 -> "RESOURCE_NOT_FOUND";
			default -> "REQUEST_FAILED";
		};

		String message = Objects.requireNonNullElse(exception.getReason(), "알림 요청을 처리하지 못했습니다.");

		return ResponseEntity.status(exception.getStatusCode())
			.cacheControl(CacheControl.noStore())
			.body(new ApiError(code, message));
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	public ResponseEntity<Void> unsupportedAccept() {
		// sendError()를 사용하지 않아 /error로 재디스패치되지 않는다.
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).cacheControl(CacheControl.noStore()).build();
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.cacheControl(CacheControl.noStore())
			.body(new ApiError("INTERNAL_SERVER_ERROR", "알림 요청을 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}