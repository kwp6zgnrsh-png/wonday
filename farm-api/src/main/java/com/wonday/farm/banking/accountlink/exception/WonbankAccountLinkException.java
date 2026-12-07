package com.wonday.farm.banking.accountlink.exception;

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

		Objects.requireNonNull(status, "오류 상태가 필요합니다.");

		if (!status.is4xxClientError() && !status.is5xxServerError()) {
			throw new IllegalArgumentException("오류 응답 상태가 올바르지 않습니다.");
		}

		if (code == null || !code.matches("[A-Z0-9_]{1,64}")) {
			throw new IllegalArgumentException("오류 코드가 올바르지 않습니다.");
		}

		this.status = status;
		this.code = code;
	}
}