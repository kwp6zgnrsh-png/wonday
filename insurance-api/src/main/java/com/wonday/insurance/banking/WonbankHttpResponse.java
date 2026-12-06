package com.wonday.insurance.banking;

import java.util.Objects;

/* kwp6zgnrsh */
public record WonbankHttpResponse(int statusCode, String body) {

	public WonbankHttpResponse {
		if (statusCode < 100 || statusCode > 599) {
			throw new IllegalArgumentException("유효하지 않은 HTTP 상태 코드입니다.");
		}

		Objects.requireNonNull(body, "응답 본문이 필요합니다.");
	}

	boolean isSuccessful() {
		return statusCode >= 200 && statusCode < 300;
	}

	@Override
	public String toString() {
		return "WonbankHttpResponse[statusCode=" + statusCode + ", body=REDACTED]";
	}
}