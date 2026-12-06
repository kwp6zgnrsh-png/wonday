package com.wonday.insurance.banking;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = WonbankCallbackApi.class)
class WonbankCallbackErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		if (exception.getStatusCode().value() == 409) {
			return error(HttpStatus.CONFLICT, "CALLBACK_EVENT_CONFLICT", "같은 이벤트 ID의 저장 내용과 일치하지 않습니다.");
		}

		return error(HttpStatus.BAD_REQUEST, "INVALID_CALLBACK", "콜백 헤더와 이벤트 내용을 확인해 주세요.");
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ApiError> invalidBody() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_CALLBACK", "콜백 요청 본문을 확인해 주세요.");
	}

	@ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class,
		TransactionTimedOutException.class})
	ResponseEntity<ApiError> unavailable() {
		return error(HttpStatus.SERVICE_UNAVAILABLE, "CALLBACK_STORAGE_UNAVAILABLE",
			"콜백 수신 결과를 저장하지 못했습니다. 다시 전송해 주세요.");
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	ResponseEntity<ApiError> unsupportedContentType() {
		return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
			"Content-Type은 application/json이어야 합니다.");
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	ResponseEntity<Void> notAcceptable() {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).cacheControl(CacheControl.noStore()).build();
	}

	private ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ApiError(code, message));
	}

	/* kwp6zgnrsh */
	record ApiError(String code, String message) {
	}
}