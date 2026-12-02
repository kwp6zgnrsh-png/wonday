package com.wonday.wonbankapi.onewon.service;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Objects;

import org.springframework.stereotype.Component;

@Component
public class OneWonCodeGenerator {

	private final SecureRandom random;

	public OneWonCodeGenerator() {
		this(new SecureRandom());
	}

	// 같은 패키지의 단위 테스트에서 난수 경계값을 지정할 때 사용한다.
	OneWonCodeGenerator(SecureRandom random) {
		this.random = Objects.requireNonNull(random);
	}

	public String generate() {
		int number = random.nextInt(1_000_000);

		return String.format(Locale.ROOT, "%06d", number);
	}
}