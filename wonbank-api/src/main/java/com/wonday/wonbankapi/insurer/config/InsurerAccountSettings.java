package com.wonday.wonbankapi.insurer.config;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class InsurerAccountSettings {

	private final String operatingAccountRef;

	public InsurerAccountSettings(@Value("${wonbank.insurer.operating-account-ref:}") String operatingAccountRef) {
		this.operatingAccountRef = normalize(operatingAccountRef);
	}

	public String requireOperatingAccountRef() {
		if (operatingAccountRef.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "보험사 공용 계좌가 설정되지 않았습니다.");
		}

		return operatingAccountRef;
	}

	private static String normalize(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}

		try {
			String canonical = UUID.fromString(value).toString();

			if (!canonical.equalsIgnoreCase(value)) {
				throw new IllegalArgumentException();
			}

			return canonical;
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException("WONBANK_INSURER_OPERATING_ACCOUNT_REF는 UUID 형식이어야 합니다.", exception);
		}
	}
}