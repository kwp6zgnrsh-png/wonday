package com.wonday.wonbankapi.account.exception;

import java.sql.SQLException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.api.AccountApi;

@RestControllerAdvice(assignableTypes = AccountApi.class)
public class AccountErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 404 -> "RESOURCE_NOT_FOUND";
			default -> "INVALID_REQUEST";
		};

		return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(code, exception.getReason()));
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<ApiError> invalidParameter() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "조회 커서와 개수는 올바른 숫자로 전달해 주세요."));
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ApiError> integrity(DataIntegrityViolationException exception) {
		for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sqlException && sqlException.getErrorCode() == 1062) {
				return ResponseEntity.status(HttpStatus.CONFLICT)
					.body(new ApiError("ACCOUNT_CONFLICT", "계좌 식별값이 중복되어 개설하지 못했습니다."));
			}
		}

		return internalError();
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return internalError();
	}

	private ResponseEntity<ApiError> internalError() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(new ApiError("INTERNAL_SERVER_ERROR", "계좌 요청을 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}