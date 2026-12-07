package com.wonday.farm.banking.onewon.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.exception.OneWonApiErrorHandler.ApiError;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;

@DisplayName("1원 인증 오류 응답의 HTTP 계약과 민감정보 보호 단위 테스트")
class OneWonApiErrorHandlerTest {

	private final OneWonApiErrorHandler handler = new OneWonApiErrorHandler();

	@ParameterizedTest
	@CsvSource({"INVALID_CODE,400,ONE_WON_INVALID_CODE", "EXPIRED,410,ONE_WON_EXPIRED", "LOCKED,429,ONE_WON_LOCKED",
		"INVALID_REQUEST,400,INVALID_REQUEST", "NOT_AUTHORIZED,403,ONE_WON_NOT_AUTHORIZED",
		"NOT_FOUND,404,ONE_WON_NOT_FOUND", "CONFLICT,409,ONE_WON_CONFLICT",
		"AUTHENTICATION_FAILED,503,SERVICE_UNAVAILABLE", "UNAVAILABLE,503,SERVICE_UNAVAILABLE"})
	@DisplayName("인증 업무 사유마다 상태와 오류 코드를 유지하고 남은 횟수는 필요한 경우만 노출한다")
	void mapsVerificationFailure(Reason reason, int status, String code) {
		ResponseEntity<ApiError> response = handler.verification(new WonbankOneWonException(reason, 2));
		ApiError body = assertResponse(response, status, code);
		if (reason == Reason.INVALID_CODE) assertThat(body.remainingAttempts()).isEqualTo(2);
		else if (reason == Reason.EXPIRED || reason == Reason.LOCKED) assertThat(body.remainingAttempts()).isZero();
		else assertThat(body.remainingAttempts()).isNull();
	}

	@ParameterizedTest
	@CsvSource({"TIMEOUT,504,WONBANK_TIMEOUT", "INVALID_RESPONSE,502,WONBANK_INVALID_RESPONSE",
		"RESPONSE_TOO_LARGE,502,WONBANK_INVALID_RESPONSE", "NOT_CONFIGURED,503,SERVICE_UNAVAILABLE",
		"INTERRUPTED,503,SERVICE_UNAVAILABLE", "TRANSPORT_ERROR,503,SERVICE_UNAVAILABLE"})
	@DisplayName("응답 불명·형식 오류·통신 장애를 다른 HTTP 상태로 반환한다")
	void mapsCommunicationFailure(WonbankCommunicationException.Reason reason, int status, String code) {
		assertResponse(handler.communication(new WonbankCommunicationException(reason)), status, code);
	}

	@ParameterizedTest
	@CsvSource({"BAD_REQUEST,INVALID_REQUEST", "UNAUTHORIZED,UNAUTHORIZED", "FORBIDDEN,ACCESS_DENIED",
		"NOT_FOUND,RESOURCE_NOT_FOUND", "CONFLICT,REQUEST_CONFLICT", "SERVICE_UNAVAILABLE,SERVICE_UNAVAILABLE",
		"GONE,REQUEST_FAILED"})
	@DisplayName("예상한 요청 예외는 상태와 안내를 보존하고 원인 예외를 응답하지 않는다")
	void mapsExpectedFailure(HttpStatus status, String code) {
		ResponseStatusException failure = new ResponseStatusException(status, "요청 상태를 다시 확인해 주세요.",
			new IllegalStateException("private-cause"));
		ApiError body = assertResponse(handler.expected(failure), status.value(), code);
		assertThat(body.message()).isEqualTo("요청 상태를 다시 확인해 주세요.").doesNotContain("private-cause");
	}

	@Test
	@DisplayName("사유 없는 예외와 입력·충돌·미디어·예상 밖 오류에도 JSON과 no-store를 적용한다")
	void returnsSafeCommonErrors() {
		ApiError unspecified = assertResponse(handler.expected(new ResponseStatusException(HttpStatus.CONFLICT)), 409, "REQUEST_CONFLICT");
		assertThat(unspecified.message()).isEqualTo("인증 요청을 처리하지 못했습니다.");
		assertResponse(handler.invalid(), 400, "INVALID_REQUEST");
		assertResponse(handler.conflict(), 409, "REQUEST_CONFLICT");
		assertResponse(handler.unavailable(), 503, "SERVICE_UNAVAILABLE");
		assertResponse(handler.unsupportedMediaType(), 415, "UNSUPPORTED_MEDIA_TYPE");
		assertResponse(handler.unacceptableMediaType(), 406, "NOT_ACCEPTABLE");
		assertResponse(handler.unexpected(), 500, "INTERNAL_SERVER_ERROR");
	}

	private static ApiError assertResponse(ResponseEntity<ApiError> response, int status, String code) {
		assertThat(response.getStatusCode().value()).isEqualTo(status);
		assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
		assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
		ApiError body = java.util.Objects.requireNonNull(response.getBody());
		assertThat(body.code()).isEqualTo(code);
		assertThat(body.message()).isNotBlank();
		return body;
	}
}
