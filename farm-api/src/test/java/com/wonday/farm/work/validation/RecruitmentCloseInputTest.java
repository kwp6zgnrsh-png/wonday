package com.wonday.farm.work.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import com.wonday.farm.work.dto.RecruitmentCloseRequest;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

@DisplayName("WORK-05 입력 정규화 RecruitmentCloseInput")
class RecruitmentCloseInputTest {
	private static final String HEX = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

	private static void invalid(Runnable call) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(RecruitmentCloseException.class, e -> {
			assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
			assertThat(e.code()).isEqualTo("INVALID_REQUEST");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"1", "9", "10", "101", "9223372036854775807"})
	@DisplayName("ID: 선행 0 없는 양수, long 최대값까지 허용")
	void validIds(String value) { assertThat(RecruitmentCloseInput.id(value)).isEqualTo(Long.parseLong(value)); }

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "0", "00", "01", "-1", "+1", " 1", "1 ", "1\n", "1.0", "1e3", "abc", "0x10", "١",
		"9223372036854775808", "99999999999999999999", "1,2", "１"})
	@DisplayName("ID 거절: 0·음수·선행 0·공백·소수·지수·문자·전각/아랍 숫자·범위 초과·null")
	void invalidIds(String value) { invalid(() -> RecruitmentCloseInput.id(value)); }

	@Test
	@DisplayName("요청 키: UUID v4 대문자·혼합은 소문자로 정규화")
	void keyNormalized() {
		assertThat(RecruitmentCloseInput.requestKey("F47AC10B-58CC-4372-A567-0E02B2C3D479")).isEqualTo("f47ac10b-58cc-4372-a567-0e02b2c3d479");
		assertThat(RecruitmentCloseInput.requestKey("f47ac10b-58cc-4372-a567-0e02b2c3d479")).isEqualTo("f47ac10b-58cc-4372-a567-0e02b2c3d479");
		assertThat(RecruitmentCloseInput.requestKey("f47ac10b-58cc-4372-B567-0e02b2c3d479")).isEqualTo("f47ac10b-58cc-4372-b567-0e02b2c3d479");
	}

	@ParameterizedTest
	@ValueSource(strings = {"8", "9", "a", "b", "A", "B"})
	@DisplayName("요청 키: v4 variant 8·9·a·b 허용")
	void variants(String variant) {
		assertThat(RecruitmentCloseInput.requestKey("f47ac10b-58cc-4372-" + variant + "567-0e02b2c3d479")).startsWith("f47ac10b");
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "f47ac10b-58cc-1372-a567-0e02b2c3d479", "f47ac10b-58cc-3372-a567-0e02b2c3d479",
		"f47ac10b-58cc-5372-a567-0e02b2c3d479", "f47ac10b-58cc-4372-c567-0e02b2c3d479", "f47ac10b-58cc-4372-7567-0e02b2c3d479",
		"00000000-0000-0000-0000-000000000000", "f47ac10b58cc4372a5670e02b2c3d479", "{f47ac10b-58cc-4372-a567-0e02b2c3d479}",
		" f47ac10b-58cc-4372-a567-0e02b2c3d479", "f47ac10b-58cc-4372-a567-0e02b2c3d479 ", "f47ac10b-58cc-4372-a567-0e02b2c3d479\n",
		"g47ac10b-58cc-4372-a567-0e02b2c3d479", "f47ac10b-58cc-4372-a567-0e02b2c3d47", "f47ac10b-58cc-4372-a567-0e02b2c3d4790",
		"f47ac10b-58cc-4372-a567-0e02b2c3d479,9b2c4f1e-7d3a-4c5b-8e6f-0a1b2c3d4e5f", "urn:uuid:f47ac10b-58cc-4372-a567-0e02b2c3d479"})
	@DisplayName("요청 키 거절: v4 아님·variant 오류·nil·하이픈 없음·괄호·공백·개행·16진 외·길이·쉼표 결합·URN·null")
	void invalidKeys(String key) { invalid(() -> RecruitmentCloseInput.requestKey(key)); }

	@Test
	@DisplayName("명단 확인값: 64자 16진수, 대문자는 소문자로 정규화")
	void version() {
		assertThat(RecruitmentCloseInput.version(new RecruitmentCloseRequest(HEX))).isEqualTo(HEX);
		assertThat(RecruitmentCloseInput.version(new RecruitmentCloseRequest(HEX.toUpperCase()))).isEqualTo(HEX);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcde",
		"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef0",
		"g123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
		" 123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
		"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef ",
		"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcde\n",
		"０123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"})
	@DisplayName("명단 확인값 거절: 누락·짧음·김·16진 외·공백·개행·전각")
	void invalidVersions(String value) { invalid(() -> RecruitmentCloseInput.version(new RecruitmentCloseRequest(value))); }

	@Test
	@DisplayName("명단 확인값 거절: 본문 자체가 null")
	void nullRequest() { invalid(() -> RecruitmentCloseInput.version(null)); }

	@Test
	@DisplayName("요청 지문: 같은 입력 같은 값, 공고·일정·확인값 하나만 달라도 다른 값, 64자 소문자 SHA-256")
	void fingerprint() throws Exception {
		var base = RecruitmentCloseInput.fingerprint(101, 201, HEX);
		assertThat(base).matches("[0-9a-f]{64}").isEqualTo(RecruitmentCloseInput.fingerprint(101, 201, HEX));
		assertThat(RecruitmentCloseInput.fingerprint(102, 201, HEX)).isNotEqualTo(base);
		assertThat(RecruitmentCloseInput.fingerprint(101, 202, HEX)).isNotEqualTo(base);
		assertThat(RecruitmentCloseInput.fingerprint(101, 201, HEX.replace('0', '1'))).isNotEqualTo(base);
		// 길이 접두로 경계 이동 충돌이 없다: (1, 12) vs (11, 2)
		assertThat(RecruitmentCloseInput.fingerprint(1, 12, HEX)).isNotEqualTo(RecruitmentCloseInput.fingerprint(11, 2, HEX));
		String canonical = "28:recruitment-close-request-v13:1013:20164:" + HEX;
		var expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
		assertThat(base).isEqualTo(expected);
	}

	@Test
	@DisplayName("part: null은 -1:, 값은 길이:값, 구분 문자가 있어도 경계가 유지")
	void part() {
		var out = new StringBuilder();
		RecruitmentCloseInput.part(out, null);
		RecruitmentCloseInput.part(out, "a:b");
		RecruitmentCloseInput.part(out, 12L);
		RecruitmentCloseInput.part(out, "한글");
		assertThat(out).hasToString("-1:3:a:b2:122:한글");
		var a = new StringBuilder(); RecruitmentCloseInput.part(a, "1:2"); RecruitmentCloseInput.part(a, "3");
		var b = new StringBuilder(); RecruitmentCloseInput.part(b, "1"); RecruitmentCloseInput.part(b, "2:3");
		assertThat(RecruitmentCloseInput.hash(a)).isNotEqualTo(RecruitmentCloseInput.hash(b));
		var nul = new StringBuilder(); RecruitmentCloseInput.part(nul, null);
		var text = new StringBuilder(); RecruitmentCloseInput.part(text, "null");
		assertThat(RecruitmentCloseInput.hash(nul)).isNotEqualTo(RecruitmentCloseInput.hash(text));
	}

	@Test
	@DisplayName("오류 메시지에 입력 원문을 포함하지 않음")
	void noEcho() {
		assertThatThrownBy(() -> RecruitmentCloseInput.id("SECRET-INPUT")).hasMessageNotContaining("SECRET-INPUT");
		assertThatThrownBy(() -> RecruitmentCloseInput.requestKey("SECRET-INPUT")).hasMessageNotContaining("SECRET-INPUT");
		assertThatThrownBy(() -> RecruitmentCloseInput.version(new RecruitmentCloseRequest("SECRET-INPUT"))).hasMessageNotContaining("SECRET-INPUT");
	}
}
