package com.wonday.wonbankapi.accountverification.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.accountverification.api.AccountVerificationApi;

@RestControllerAdvice(assignableTypes = AccountVerificationApi.class)
public class AccountVerificationErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 400 -> "INVALID_REQUEST";
			case 401 -> "INVALID_SERVICE_TOKEN";
			case 403 -> "SERVICE_ACCESS_DENIED";
			case 409 -> "IDEMPOTENCY_CONFLICT";
			case 503 -> "SERVICE_UNAVAILABLE";
			default -> "REQUEST_FAILED";
		};

		String message = exception.getReason() == null ? "요청을 처리하지 못했습니다." : exception.getReason();

		return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(code, message));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	public ResponseEntity<ApiError> invalid() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "계좌 확인 요청 정보를 확인해 주세요."));
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ApiError> unsupportedMediaType() {
		return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
			.body(new ApiError("UNSUPPORTED_MEDIA_TYPE", "Content-Type은 application/json이어야 합니다."));
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	public ResponseEntity<ApiError> unacceptableMediaType() {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
			.body(new ApiError("NOT_ACCEPTABLE", "응답 형식은 application/json입니다."));
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(new ApiError("INTERNAL_SERVER_ERROR", "계좌 확인 요청을 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}