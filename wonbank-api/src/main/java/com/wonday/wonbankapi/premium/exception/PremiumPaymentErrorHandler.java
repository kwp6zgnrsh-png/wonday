package com.wonday.wonbankapi.premium.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.exception.AccountBalanceException;
import com.wonday.wonbankapi.premium.api.PremiumPaymentApi;

@RestControllerAdvice(assignableTypes = PremiumPaymentApi.class)
public class PremiumPaymentErrorHandler {

	@ExceptionHandler(PremiumPaymentBalanceException.class)
	public ResponseEntity<ApiError> insufficientBalance(PremiumPaymentBalanceException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError(exception.code(), exception.getReason()));
	}

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		String code = switch (exception.getStatusCode().value()) {
			case 400 -> "INVALID_REQUEST";
			case 401 -> "INVALID_SERVICE_TOKEN";
			case 403 -> "PREMIUM_PAYMENT_NOT_AUTHORIZED";
			case 409 -> "PREMIUM_PAYMENT_CONFLICT";
			case 503 -> "PREMIUM_PAYMENT_UNAVAILABLE";
			default -> "REQUEST_FAILED";
		};

		return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(code, exception.getReason()));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ApiError> invalidRequest() {
		return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "보험 계약·납부 회차·회원·동의와 정수 금액을 확인해 주세요."));
	}

	@ExceptionHandler(AccountBalanceException.class)
	public ResponseEntity<ApiError> balanceConflict() {
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.body(new ApiError("PREMIUM_PAYMENT_CONFLICT", "보험료 수납을 처리할 수 없습니다. 계좌와 출금 가능 잔액을 확인해 주세요."));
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
			.body(new ApiError("INTERNAL_SERVER_ERROR", "보험료 수납 요청을 처리하지 못했습니다."));
	}

	public record ApiError(String code, String message) {
	}
}