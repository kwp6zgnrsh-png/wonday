package com.wonday.insurance.assessment;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/* kwp6zgnrsh */
@RestControllerAdvice(assignableTypes = WeatherAssessmentAdminApi.class)
class WeatherAssessmentErrorHandler {

	@ExceptionHandler(WeatherAssessmentRequestException.class)
	ResponseEntity<ApiError> requestFailed(WeatherAssessmentRequestException exception) {
		return ResponseEntity.status(exception.getStatus())
			.cacheControl(CacheControl.noStore())
			.body(new ApiError(exception.getErrorCode(), exception.getMessage()));
	}

	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<ApiError> accessFailed(ResponseStatusException exception) {
		ApiError error = switch (exception.getStatusCode().value()) {
			case 401 -> new ApiError("AUTHENTICATION_REQUIRED", "다시 로그인해 주세요.");

			case 403 -> new ApiError("ACCESS_DENIED", "관리자 권한이 필요합니다.");

			default -> new ApiError("REQUEST_REJECTED", "요청을 처리할 수 없습니다.");
		};

		return ResponseEntity.status(exception.getStatusCode()).cacheControl(CacheControl.noStore()).body(error);
	}

	record ApiError(String code, String message) {
	}
}