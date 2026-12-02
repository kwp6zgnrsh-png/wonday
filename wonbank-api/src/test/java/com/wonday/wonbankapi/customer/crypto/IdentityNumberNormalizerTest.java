package com.wonday.wonbankapi.customer.crypto;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("고객 식별번호 정규화 단위 테스트")
class IdentityNumberNormalizerTest {

	@ParameterizedTest
	@ValueSource(strings = {"0000000000000", "000000-0000000", "  000000-0000000  "})
	@DisplayName("하이픈과 앞뒤 공백을 제거하여 숫자 13자리로 통일한다")
	void normalizesSupportedFormats(String number) {
		assertThat(IdentityNumberNormalizer.normalize(number)).isEqualTo(TestFixtures.IDENTITY_NUMBER);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "123", "00000000000000", "000000 0000000", "00000-00000000", "000000-abcdefg"})
	@DisplayName("누락되거나 길이 구분자 숫자 형식이 잘못된 식별번호는 거부한다")
	void rejectsInvalidFormats(String number) {
		assertThatThrownBy(() -> IdentityNumberNormalizer.normalize(number)).isInstanceOf(IllegalArgumentException.class);
	}
}
