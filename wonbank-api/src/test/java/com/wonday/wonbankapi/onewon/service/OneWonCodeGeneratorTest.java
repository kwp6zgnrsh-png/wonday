package com.wonday.wonbankapi.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.security.SecureRandom;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("1원 인증번호 생성")
class OneWonCodeGeneratorTest {

	@Mock
	private SecureRandom random;

	@ParameterizedTest(name = "{0} → {1}")
	@MethodSource("codeCases")
	@DisplayName("난수를 앞자리 0을 유지한 숫자 6자리로 변환한다")
	void generatesSixDigitCode(int number, String expected) {
		when(random.nextInt(1_000_000)).thenReturn(number);

		OneWonCodeGenerator generator = new OneWonCodeGenerator(random);

		assertThat(generator.generate()).isEqualTo(expected);

		verify(random).nextInt(1_000_000);
	}

	static Stream<Arguments> codeCases() {
		return Stream.of(Arguments.of(0, "000000"), Arguments.of(1, "000001"), Arguments.of(123, "000123"),
			Arguments.of(999_999, "999999"));
	}
}