package com.wonday.insurance.premium;

import java.util.Objects;

import org.springframework.http.HttpStatus;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
class PremiumBillingException extends RuntimeException {

	private final HttpStatus status;
	private final String code;

	PremiumBillingException(
		HttpStatus status,
		String code,
		String message
	) {
		super(message);

		this.status = Objects.requireNonNull(status);
		this.code = Objects.requireNonNull(code);
	}
}