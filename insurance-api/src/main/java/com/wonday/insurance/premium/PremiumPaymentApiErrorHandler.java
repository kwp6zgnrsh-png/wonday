package com.wonday.insurance.premium;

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

import com.wonday.insurance.banklink.WonbankAccountLinkException;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = PremiumPaymentApi.class)
class PremiumPaymentApiErrorHandler {

	@ExceptionHandler(WonbankAccountLinkException.class)
	ResponseEntity<ApiError> accountUnavailable(WonbankAccountLinkException exception) {
		return error(exception.getStatus(), exception.getCode(), exception.getMessage());
	}

	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<ApiError> accessFailed(ResponseStatusException exception) {
		if (exception.getStatusCode().value() == 401) {
			return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "다시 로그인해 주세요.");
		}

		if (exception.getStatusCode().value() == 403) {
			return error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "근로자 회원만 사용할 수 있습니다.");
		}

		return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "보험료 납부 요청을 처리하지 못했습니다.");
	}

	@ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class,
		TransactionTimedOutException.class})
	ResponseEntity<ApiError> storageFailed() {
		return error(HttpStatus.SERVICE_UNAVAILABLE, "PREMIUM_PAYMENT_STORAGE_UNAVAILABLE",
			"납부 상태를 저장하거나 확인하지 못했습니다. 이미 출금됐을 수 있으므로 같은 계약과 회차로 다시 확인해 주세요.");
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