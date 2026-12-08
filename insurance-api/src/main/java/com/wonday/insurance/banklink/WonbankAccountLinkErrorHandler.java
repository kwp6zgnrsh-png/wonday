package com.wonday.insurance.banklink;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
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
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankCommunicationException;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = {WonbankAccountLinkApi.class, InsuranceHoneyBalanceApi.class})
class WonbankAccountLinkErrorHandler {

	@ExceptionHandler(WonbankAccountLinkException.class)
	ResponseEntity<ApiError> accountLinkFailed(WonbankAccountLinkException exception) {
		return error(exception.getStatus(), exception.getCode(), exception.getMessage());
	}

	@ExceptionHandler(WonbankCommunicationException.class)
	ResponseEntity<ApiError> communicationFailed(WonbankCommunicationException exception) {
		return switch (exception.getReason()) {
			case NOT_CONFIGURED ->
				error(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_NOT_CONFIGURED", "원뱅킹 연동이 활성화되지 않았습니다.");

			case TIMEOUT -> error(HttpStatus.GATEWAY_TIMEOUT, "WONBANK_TIMEOUT", "원뱅킹 동의 검증 응답을 받지 못했습니다. 다시 시도해 주세요.");

			case INVALID_RESPONSE, RESPONSE_TOO_LARGE ->
				error(HttpStatus.BAD_GATEWAY, "INVALID_WONBANK_RESPONSE", "원뱅킹 응답을 확인할 수 없습니다.");

			case TRANSPORT_ERROR, INTERRUPTED -> error(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_COMMUNICATION_FAILED",
				"원뱅킹과 통신하지 못했습니다. 잠시 후 다시 시도해 주세요.");
		};
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
		MethodArgumentTypeMismatchException.class})
	ResponseEntity<ApiError> invalidRequest() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT_LINK_REQUEST", "계좌 사용 목적과 계좌·동의 정보를 확인해 주세요.");
	}

	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<ApiError> accessFailed(ResponseStatusException exception) {
		return switch (exception.getStatusCode().value()) {
			case 400 -> invalidRequest();

			case 401 -> error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "다시 로그인해 주세요.");

			case 403 -> error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "근로자 회원만 사용할 수 있습니다.");

			default -> unexpected();
		};
	}

	@ExceptionHandler(OptimisticLockingFailureException.class)
	ResponseEntity<ApiError> concurrentChange() {
		return error(HttpStatus.CONFLICT, "WONBANK_ACCOUNT_SETTING_CHANGED", "계좌 설정이 변경되었습니다. 현재 설정을 확인하고 다시 시도해 주세요.");
	}

	@ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class,
		TransactionTimedOutException.class})
	ResponseEntity<ApiError> storageFailed() {
		return error(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_ACCOUNT_STORAGE_UNAVAILABLE",
			"계좌 설정 처리를 완료하지 못했습니다. 현재 설정을 조회한 뒤 다시 시도해 주세요.");
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	ResponseEntity<ApiError> unsupportedMediaType() {
		return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
			"요청 본문은 application/json 형식으로 보내 주세요.");
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	ResponseEntity<Void> notAcceptable() {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).cacheControl(CacheControl.noStore()).build();
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ApiError> unexpected() {
		return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "계좌 연결 요청을 처리하지 못했습니다.");
	}

	private ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ApiError(code, message));
	}

	/* kwp6zgnrsh */
	record ApiError(String code, String message) {
	}
}