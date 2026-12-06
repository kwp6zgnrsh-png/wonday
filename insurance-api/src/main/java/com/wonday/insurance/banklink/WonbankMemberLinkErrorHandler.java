package com.wonday.insurance.banklink;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankCommunicationException;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = WonbankMemberLinkApi.class)
class WonbankMemberLinkErrorHandler {

	@ExceptionHandler(WonbankMemberLinkException.class)
	ResponseEntity<ApiError> memberLinkFailed(WonbankMemberLinkException exception) {
		return error(exception.getStatus(), exception.getCode(), exception.getMessage());
	}

	@ExceptionHandler(WonbankCommunicationException.class)
	ResponseEntity<ApiError> communicationFailed(WonbankCommunicationException exception) {
		return switch (exception.getReason()) {
			case NOT_CONFIGURED ->
				error(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_NOT_CONFIGURED", "원뱅킹 연동이 활성화되지 않았습니다.");

			case TIMEOUT -> error(HttpStatus.GATEWAY_TIMEOUT, "WONBANK_TIMEOUT",
				"원뱅킹 응답을 확인하지 못했습니다. " + "연결이 반영됐을 수 있으므로 같은 회원 정보로 다시 시도해 주세요.");

			case INVALID_RESPONSE, RESPONSE_TOO_LARGE ->
				error(HttpStatus.BAD_GATEWAY, "INVALID_WONBANK_RESPONSE", "원뱅킹 응답을 확인할 수 없습니다.");

			case TRANSPORT_ERROR, INTERRUPTED -> error(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_COMMUNICATION_FAILED",
				"원뱅킹 응답을 확인하지 못했습니다. " + "잠시 후 같은 회원 정보로 다시 시도해 주세요.");
		};
	}

	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<ApiError> accessFailed(ResponseStatusException exception) {
		String code;
		String message;

		switch (exception.getStatusCode().value()) {
			case 401 -> {
				code = "AUTHENTICATION_REQUIRED";
				message = "다시 로그인해 주세요.";
			}

			case 403 -> {
				code = "ACCESS_DENIED";
				message = "근로자 회원만 사용할 수 있습니다.";
			}

			default -> {
				code = "REQUEST_REJECTED";
				message = "요청을 처리할 수 없습니다.";
			}
		}

		return ResponseEntity.status(exception.getStatusCode())
			.cacheControl(CacheControl.noStore())
			.body(new ApiError(code, message));
	}

	@ExceptionHandler(DataAccessException.class)
	ResponseEntity<ApiError> storageFailed() {
		return error(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_LINK_STORAGE_UNAVAILABLE",
			"연결 정보 저장 또는 조회를 완료하지 못했습니다. " + "잠시 후 다시 확인해 주세요.");
	}

	private ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ApiError(code, message));
	}

	/* kwp6zgnrsh */
	record ApiError(String code, String message) {
	}
}