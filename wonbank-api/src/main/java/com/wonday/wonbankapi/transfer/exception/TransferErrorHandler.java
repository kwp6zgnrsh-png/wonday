package com.wonday.wonbankapi.transfer.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.exception.AccountBalanceException;
import com.wonday.wonbankapi.transfer.api.TransferApi;

@RestControllerAdvice(assignableTypes = TransferApi.class)
public class TransferErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 400 -> "INVALID_REQUEST";
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 404 -> "RESOURCE_NOT_FOUND";
			case 409 -> "TRANSFER_CONFLICT";
			case 503 -> "TRANSFER_UNAVAILABLE";
			default -> "REQUEST_FAILED";
		};

		return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(code, exception.getReason()));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ApiError> invalidRequest() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "계좌 정보와 양수인 정수 금액을 확인해 주세요."));
	}

	@ExceptionHandler({TransferRejectedException.class, AccountBalanceException.class})
	public ResponseEntity<ApiError> rejected() {
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.body(new ApiError(TransferRejectedException.CODE, TransferRejectedException.MESSAGE));
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ApiError> unsupportedMediaType() {
		return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
			.body(new ApiError("UNSUPPORTED_MEDIA_TYPE", "Content-Type은 application/json이어야 합니다."));
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	public ResponseEntity<Void> notAcceptable() {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).build();
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(new ApiError("INTERNAL_SERVER_ERROR", "이체 요청을 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}