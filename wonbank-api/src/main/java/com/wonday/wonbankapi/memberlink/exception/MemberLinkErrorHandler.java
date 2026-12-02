package com.wonday.wonbankapi.memberlink.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.memberlink.api.MemberLinkApi;

@RestControllerAdvice(assignableTypes = MemberLinkApi.class)
public class MemberLinkErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 404 -> "CUSTOMER_MATCH_NOT_FOUND";
			case 403 -> "CUSTOMER_UNAVAILABLE";
			case 409 -> "EXTERNAL_MEMBER_ALREADY_LINKED";
			default -> "INVALID_REQUEST";
		};

		return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(code, exception.getReason()));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	public ResponseEntity<ApiError> invalid() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "회원 연결 요청 정보를 확인해 주세요."));
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ApiError> integrity(DataIntegrityViolationException exception) {
		for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException violation) {
				String key = violation.getConstraintName();

				if (key == null) {
					continue;
				}

				String normalized = key.replace("`", "").replace("'", "").replace("\"", "");

				if (normalized.equals("uq_external_member_active") || normalized.endsWith(
					".uq_external_member_active")) {
					return ResponseEntity.status(HttpStatus.CONFLICT)
						.body(new ApiError("EXTERNAL_MEMBER_ALREADY_LINKED", "이미 연결된 외부 회원입니다."));
				}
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
			.body(new ApiError("INTERNAL_SERVER_ERROR", "회원 연결 요청을 처리하지 못했습니다."));
	}

	@ExceptionHandler(OneWonVerificationRequiredException.class)
	public ResponseEntity<ApiError> verificationRequired(OneWonVerificationRequiredException exception) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
			.body(new ApiError("ONE_WON_VERIFICATION_REQUIRED", exception.getMessage()));
	}

	public record ApiError(String code, String message) {
	}
}