package com.wonday.insurance.assessment;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
class WeatherAssessmentPublishException extends RuntimeException {

	private final String errorCode;

	WeatherAssessmentPublishException(
		String errorCode,
		String message
	) {
		super(message);
		this.errorCode = errorCode;
	}

	WeatherAssessmentPublishException(
		String errorCode,
		String message,
		Throwable cause
	) {
		super(message, cause);
		this.errorCode = errorCode;
	}
}