package com.wonday.farm.banking.callback.exception;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.api.WonbankCallbackApi;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = WonbankCallbackApi.class)
public class WonbankCallbackErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		return switch (exception.getStatusCode().value()) {
			case 400 -> invalidBody();
			case 409 -> error(HttpStatus.CONFLICT, "CALLBACK_EVENT_CONFLICT", "같은 이벤트 ID의 저장 내용과 일치하지 않습니다.");
			case 415 -> unsupportedContentType();
			default -> unexpected();
		};
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ApiError> invalidBody() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_CALLBACK", "콜백 헤더와 이벤트 내용을 확인해 주세요.");
	}

	@ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class,
		TransactionTimedOutException.class})
	public ResponseEntity<ApiError> unavailable() {
		return error(HttpStatus.SERVICE_UNAVAILABLE, "CALLBACK_STORAGE_UNAVAILABLE",
			"콜백 수신 결과를 저장하지 못했습니다. 다시 전송해 주세요.");
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ApiError> unsupportedContentType() {
		return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
			"Content-Type은 application/json이어야 합니다.");
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "콜백 수신 처리 중 오류가 발생했습니다.");
	}

	private ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ApiError(code, message));
	}

	public record ApiError(String code, String message) {
	}
}