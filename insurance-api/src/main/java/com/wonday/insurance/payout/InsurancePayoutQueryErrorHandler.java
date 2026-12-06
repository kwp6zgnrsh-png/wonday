package com.wonday.insurance.payout;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = InsurancePayoutQueryApi.class)
class InsurancePayoutQueryErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		return switch (exception.getStatusCode().value()) {
			case 400 -> error(HttpStatus.BAD_REQUEST, "INVALID_CLAIM_ID", "청구 ID를 확인해 주세요.");

			case 401 -> error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "다시 로그인해 주세요.");

			case 403 -> error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "지급 정보를 조회할 권한이 없습니다.");

			case 404 -> error(HttpStatus.NOT_FOUND, "PAYOUT_NOT_FOUND", "조회할 지급 정보를 찾을 수 없습니다.");

			default -> error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "지급 정보를 조회하지 못했습니다.");
		};
	}

	@ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class,
		TransactionTimedOutException.class})
	ResponseEntity<ApiError> unavailable() {
		return error(HttpStatus.SERVICE_UNAVAILABLE, "PAYOUT_QUERY_UNAVAILABLE", "현재 지급 정보를 조회할 수 없습니다.");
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