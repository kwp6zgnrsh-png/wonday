package com.wonday.wonbankapi.admin.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.admin.api.AdminInsurerAccountApi;
import com.wonday.wonbankapi.admin.api.AdminInsurerOperatingAccountApi;
import com.wonday.wonbankapi.insurer.exception.InsurerAccountConflictException;

@RestControllerAdvice(assignableTypes = {AdminInsurerAccountApi.class, AdminInsurerOperatingAccountApi.class, com.wonday.wonbankapi.admin.api.AdminRewardPoolAccountApi.class})
public class AdminInsurerAccountErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 404 -> "RESOURCE_NOT_FOUND";
			default -> "REQUEST_FAILED";
		};

		return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(code, exception.getReason()));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ApiError> invalidRequest() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "보험사 계좌 생성 요청 정보를 확인해 주세요."));
	}

	@ExceptionHandler(InsurerAccountConflictException.class)
	public ResponseEntity<ApiError> conflict(InsurerAccountConflictException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.body(new ApiError("INSURER_ACCOUNT_CONFLICT", exception.getMessage()));
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ApiError> integrity(DataIntegrityViolationException exception) {
		if (hasConstraint(exception, "uq_bank_customer_login") || hasConstraint(exception, "uq_bank_account_number")) {
			return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiError("INSURER_ACCOUNT_CONFLICT", "고객 또는 계좌 생성이 충돌했습니다. 다시 시도해 주세요."));
		}

		return internalError();
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return internalError();
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ApiError> unsupportedMediaType() {
		return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
			.body(new ApiError("UNSUPPORTED_MEDIA_TYPE", "Content-Type은 application/json이어야 합니다."));
	}

	private boolean hasConstraint(Throwable exception, String expected) {
		for (Throwable cause = exception; cause != null; cause = cause.getCause()) {

			if (cause instanceof ConstraintViolationException violation) {
				String name = violation.getConstraintName();

				if (name == null) {
					continue;
				}

				String normalized = name.replace("`", "").replace("'", "").replace("\"", "");

				if (normalized.equals(expected) || normalized.endsWith("." + expected)) {
					return true;
				}
			}
		}

		return false;
	}

	private ResponseEntity<ApiError> internalError() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(new ApiError("INTERNAL_SERVER_ERROR", "보험사 계좌 생성 요청을 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}