package com.wonday.wonbankapi.transaction.exception;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.transaction.api.InternalTransactionQueryApi;

@RestControllerAdvice(assignableTypes = InternalTransactionQueryApi.class)
public class InternalTransactionQueryErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 400 -> "INVALID_REQUEST";
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 404 -> "TRANSACTION_NOT_FOUND";
			default -> "REQUEST_FAILED";
		};

		return ResponseEntity.status(exception.getStatusCode())
			.cacheControl(CacheControl.noStore())
			.body(new ApiError(code, exception.getReason()));
	}

	@ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
	public ResponseEntity<ApiError> invalidRequest() {
		return ResponseEntity.badRequest()
			.cacheControl(CacheControl.noStore())
			.body(new ApiError("INVALID_REQUEST", "필수 업무 ID와 납부 회차를 양수인 정수로 입력해 주세요."));
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	public ResponseEntity<Void> notAcceptable() {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).cacheControl(CacheControl.noStore()).build();
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.cacheControl(CacheControl.noStore())
			.body(new ApiError("INTERNAL_SERVER_ERROR", "거래 결과를 조회하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}