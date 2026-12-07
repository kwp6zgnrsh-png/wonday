package com.wonday.farm.salary.payment.exception;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.salary.payment.api.SalaryPaymentQueryApi;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = SalaryPaymentQueryApi.class)
public class SalaryPaymentQueryErrorHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		return switch (exception.getStatusCode().value()) {
			case 400 -> error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "근로배정 ID를 확인해 주세요.");
			case 401 -> error(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "농업 로그인이 필요합니다.");
			case 403 -> error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "급여 지급 상태를 조회할 권한이 없습니다.");
			case 404 -> error(HttpStatus.NOT_FOUND, "SALARY_PAYMENT_NOT_FOUND", "조회 가능한 급여 지급 건이 없습니다.");
			default -> unexpected();
		};
	}

	@ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessException.class,
		CannotCreateTransactionException.class, TransactionTimedOutException.class})
	public ResponseEntity<ApiError> unavailable() {
		return error(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "현재 급여 지급 상태를 조회할 수 없습니다.");
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	public ResponseEntity<Void> notAcceptable() {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).cacheControl(CacheControl.noStore()).build();
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "급여 지급 상태 조회 중 오류가 발생했습니다.");
	}

	private ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ApiError(code, message));
	}

	public record ApiError(String code, String message) {
	}
}