package com.wonday.wonbankapi.accountgrant.exception;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.accountgrant.api.AccountGrantVerificationApi;

@RestControllerAdvice(assignableTypes = {AccountGrantVerificationApi.class, com.wonday.wonbankapi.honey.InternalHoneyBalanceApi.class})
public class AccountGrantVerificationErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		if (exception.getStatusCode().value() == 403) {
			return error(HttpStatus.FORBIDDEN, "ACCOUNT_GRANT_NOT_AUTHORIZED", "사용 가능한 계좌 동의를 확인할 수 없습니다.");
		}

		if (exception.getStatusCode().value() == 400) {
			return invalidRequest();
		}

		return unexpected();
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	public ResponseEntity<ApiError> invalidRequest() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "계좌 동의 검증 요청을 확인해 주세요.");
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ApiError> unsupportedMediaType() {
		return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
			"요청 본문은 application/json 형식으로 보내 주세요.");
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	public ResponseEntity<Void> notAcceptable() {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).cacheControl(CacheControl.noStore()).build();
	}

	@ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class,
		TransactionTimedOutException.class})
	public ResponseEntity<ApiError> unavailable() {
		return error(HttpStatus.SERVICE_UNAVAILABLE, "ACCOUNT_GRANT_VERIFICATION_UNAVAILABLE",
			"현재 계좌 동의를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.");
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "계좌 동의 검증을 처리하지 못했습니다.");
	}

	private ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ApiError(code, message));
	}

	public record ApiError(String code, String message) {
	}
}