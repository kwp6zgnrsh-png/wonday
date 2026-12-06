package com.wonday.insurance.banklink;

import java.util.Objects;

import org.springframework.http.HttpStatus;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
public class WonbankAccountLinkException extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	public WonbankAccountLinkException(HttpStatus status, String code, String message) {
		super(message);

		this.status = Objects.requireNonNull(status);
		this.code = Objects.requireNonNull(code);
	}
}