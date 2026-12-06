package com.wonday.insurance.assessment;

import org.springframework.http.HttpStatus;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
public class WeatherAssessmentRequestException extends RuntimeException {

	private final HttpStatus status;
	private final String errorCode;

	public WeatherAssessmentRequestException(
		HttpStatus status,
		String errorCode,
		String message
	) {
		super(message);
		this.status = status;
		this.errorCode = errorCode;
	}
}