package com.wonday.insurance.assessment;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
class WeatherAssessmentResultException extends RuntimeException {

	private final String errorCode;

	WeatherAssessmentResultException(String errorCode, String message) {
		super(message);
		this.errorCode = errorCode;
	}

	WeatherAssessmentResultException(String errorCode, String message, Throwable cause) {
		super(message, cause);
		this.errorCode = errorCode;
	}
}