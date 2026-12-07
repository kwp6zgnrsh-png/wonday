package com.wonday.wonbankapi.onewon.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.onewon.api.OneWonVerificationApi;
import com.wonday.wonbankapi.onewon.api.OneWonRecoveryApi;

@RestControllerAdvice(assignableTypes = {OneWonVerificationApi.class, OneWonRecoveryApi.class})
public class OneWonErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 400 -> "INVALID_REQUEST";
			case 401 -> "INVALID_SERVICE_TOKEN";
			case 403 -> "ACCESS_DENIED";
			case 404 -> "RESOURCE_NOT_FOUND";
			case 409 -> "REQUEST_CONFLICT";
			case 503 -> "ONE_WON_UNAVAILABLE";
			default -> "REQUEST_FAILED";
		};

		String message = exception.getReason() == null ? "인증 요청을 처리하지 못했습니다." : exception.getReason();

		return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(code, message));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	public ResponseEntity<ApiError> invalid() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "1원 인증 요청 정보를 확인해 주세요."));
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

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ApiError> integrity(DataIntegrityViolationException exception) {
		if (hasConstraint(exception, "uq_one_won_verification_pending")) {
			return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiError("ONE_WON_ALREADY_PENDING", "이미 진행 중인 1원 인증이 있습니다."));
		}

		if (hasConstraint(exception, "uq_external_member_active")) {
			return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiError("EXTERNAL_MEMBER_ALREADY_LINKED", "이미 연결된 외부 회원입니다."));
		}

		return internalError();
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return internalError();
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
			.body(new ApiError("INTERNAL_SERVER_ERROR", "1원 인증 요청을 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}