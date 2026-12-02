package com.wonday.wonbankapi.customer.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.api.CustomerAuthApi;

@RestControllerAdvice(assignableTypes = CustomerAuthApi.class)
public class CustomerErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException error) {
		String code = switch (error.getStatusCode().value()) {
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 409 -> "LOGIN_ID_ALREADY_EXISTS";
			default -> "INVALID_REQUEST";
		};

		return ResponseEntity.status(error.getStatusCode()).body(new ApiError(code, error.getReason()));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	public ResponseEntity<ApiError> invalid() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "필수 항목과 입력 형식을 확인해 주세요."));
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ApiError> integrity(DataIntegrityViolationException error) {
		for (Throwable cause = error; cause != null; cause = cause.getCause()) {

			if (cause instanceof org.hibernate.exception.ConstraintViolationException violation) {
				String key = violation.getConstraintName();

				if (key != null) {
					String normalized = key.replace("`", "").replace("'", "").replace("\"", "");

					if (normalized.equals("uq_bank_customer_login") || normalized.endsWith(".uq_bank_customer_login")) {
						return ResponseEntity.status(HttpStatus.CONFLICT)
							.body(new ApiError("LOGIN_ID_ALREADY_EXISTS", "이미 사용 중인 아이디입니다."));
					}

					if (normalized.equals("uq_bank_customer_identity_hmac") || normalized.endsWith(
						".uq_bank_customer_identity_hmac")) {
						return identityAlreadyRegistered();
					}
				}
			}
		}

		return internalError();
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return internalError();
	}

	@ExceptionHandler({BadCredentialsException.class, AccountStatusException.class})
	public ResponseEntity<ApiError> authenticationFailed() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
			.body(new ApiError("INVALID_CREDENTIALS", "아이디 또는 비밀번호를 확인해 주세요."));
	}

	@ExceptionHandler(IdentityAlreadyRegisteredException.class)
	public ResponseEntity<ApiError> identityAlreadyRegistered() {
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.body(new ApiError("IDENTITY_ALREADY_REGISTERED", "이미 등록된 식별번호입니다."));
	}

	private ResponseEntity<ApiError> internalError() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(new ApiError("INTERNAL_SERVER_ERROR", "요청을 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}