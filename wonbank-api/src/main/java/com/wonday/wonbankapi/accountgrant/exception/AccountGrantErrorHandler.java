package com.wonday.wonbankapi.accountgrant.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.accountgrant.api.AccountGrantApi;

@RestControllerAdvice(assignableTypes = AccountGrantApi.class)
public class AccountGrantErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 404 -> "RESOURCE_NOT_FOUND";
			case 409 -> "GRANT_CONFLICT";
			default -> "INVALID_REQUEST";
		};

		return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(code, exception.getReason()));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	public ResponseEntity<ApiError> invalid() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "동의 요청 정보를 확인해 주세요."));
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(new ApiError("INTERNAL_SERVER_ERROR", "계좌 사용 동의를 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}