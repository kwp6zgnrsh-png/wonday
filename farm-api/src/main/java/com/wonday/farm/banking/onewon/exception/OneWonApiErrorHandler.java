package com.wonday.farm.banking.onewon.exception;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

import com.wonday.farm.banking.api.WonbankConnectionQueryApi;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.api.OneWonVerificationApi;
import com.wonday.farm.member.identity.IdentityCryptoUnavailableException;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = {OneWonVerificationApi.class, WonbankConnectionQueryApi.class})
public class OneWonApiErrorHandler {

	@ExceptionHandler(WonbankOneWonException.class)
	public ResponseEntity<ApiError> verification(WonbankOneWonException exception) {
		return switch (exception.getReason()) {
			case INVALID_CODE ->
				error(400, "ONE_WON_INVALID_CODE", exception.getMessage(), exception.getRemainingAttempts());
			case EXPIRED -> error(410, "ONE_WON_EXPIRED", exception.getMessage(), 0);
			case LOCKED -> error(429, "ONE_WON_LOCKED", exception.getMessage(), 0);
			case INVALID_REQUEST -> error(400, "INVALID_REQUEST", exception.getMessage(), null);
			case NOT_AUTHORIZED -> error(403, "ONE_WON_NOT_AUTHORIZED", exception.getMessage(), null);
			case NOT_FOUND -> error(404, "ONE_WON_NOT_FOUND", exception.getMessage(), null);
			case CONFLICT -> error(409, "ONE_WON_CONFLICT", exception.getMessage(), null);
			case AUTHENTICATION_FAILED, UNAVAILABLE -> unavailable();
		};
	}

	@ExceptionHandler(WonbankCommunicationException.class)
	public ResponseEntity<ApiError> communication(WonbankCommunicationException exception) {
		return switch (exception.getReason()) {
			case TIMEOUT -> error(504, "WONBANK_TIMEOUT", "원뱅킹 응답을 확인하지 못했습니다. 같은 요청으로 다시 시도해 주세요.", null);
			case INVALID_RESPONSE, RESPONSE_TOO_LARGE ->
				error(502, "WONBANK_INVALID_RESPONSE", "원뱅킹 응답을 확인할 수 없습니다.", null);
			default -> unavailable();
		};
	}

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> expected(ResponseStatusException exception) {
		int status = exception.getStatusCode().value();

		String code = switch (status) {
			case 400 -> "INVALID_REQUEST";
			case 401 -> "UNAUTHORIZED";
			case 403 -> "ACCESS_DENIED";
			case 404 -> "RESOURCE_NOT_FOUND";
			case 409 -> "REQUEST_CONFLICT";
			case 503 -> "SERVICE_UNAVAILABLE";
			default -> "REQUEST_FAILED";
		};

		String message = exception.getReason() == null ? "인증 요청을 처리하지 못했습니다." : exception.getReason();

		return error(status, code, message, null);
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
		IllegalArgumentException.class})
	public ResponseEntity<ApiError> invalid() {
		return error(400, "INVALID_REQUEST", "1원 인증 요청 정보를 확인해 주세요.", null);
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ApiError> conflict() {
		return error(409, "REQUEST_CONFLICT", "기존 인증 요청과 회원 연결 상태를 확인해 주세요.", null);
	}

	@ExceptionHandler({IdentityCryptoUnavailableException.class, DataAccessException.class,
		CannotCreateTransactionException.class, TransactionTimedOutException.class})
	public ResponseEntity<ApiError> unavailable() {
		return error(503, "SERVICE_UNAVAILABLE", "현재 원뱅킹 인증을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.", null);
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ApiError> unsupportedMediaType() {
		return error(415, "UNSUPPORTED_MEDIA_TYPE", "Content-Type은 application/json이어야 합니다.", null);
	}

	@ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
	public ResponseEntity<ApiError> unacceptableMediaType() {
		return error(406, "NOT_ACCEPTABLE", "응답 형식은 application/json입니다.", null);
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> unexpected() {
		return error(HttpStatus.INTERNAL_SERVER_ERROR.value(), "INTERNAL_SERVER_ERROR", "인증 요청을 처리하지 못했습니다.", null);
	}

	private ResponseEntity<ApiError> error(int status, String code, String message,
		@Nullable Integer remainingAttempts) {
		return ResponseEntity.status(status)
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(new ApiError(code, message, remainingAttempts));
	}

	/* kwp6zgnrsh */
	public record ApiError(String code, String message, @Nullable Integer remainingAttempts) {
	}
}