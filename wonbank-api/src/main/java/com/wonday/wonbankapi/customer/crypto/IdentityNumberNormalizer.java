package com.wonday.wonbankapi.customer.crypto;

import java.util.regex.Pattern;

public final class IdentityNumberNormalizer {

	private static final Pattern NUMBER_PATTERN = Pattern.compile("[0-9]{6}-?[0-9]{7}");

	private IdentityNumberNormalizer() {
	}

	public static String normalize(String rawNumber) {
		if (rawNumber == null) {
			throw new IllegalArgumentException("식별번호가 필요합니다.");
		}

		String number = rawNumber.strip();

		if (!NUMBER_PATTERN.matcher(number).matches()) {
			throw new IllegalArgumentException("식별번호는 숫자 13자리 또는 6자리-7자리 형식이어야 합니다.");
		}

		return number.replace("-", "");
	}
}