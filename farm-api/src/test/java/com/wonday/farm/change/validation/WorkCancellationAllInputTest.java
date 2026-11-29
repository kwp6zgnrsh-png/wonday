package com.wonday.farm.change.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wonday.farm.change.dto.WorkCancellationAllRequest;
import com.wonday.farm.change.entity.WorkChange.Reason;
import com.wonday.farm.change.entity.WorkChange.WeatherReason;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

// 순수 입력 검증·요청 지문. Spring·DB 없음.
@DisplayName("CHANGE-05 날짜 전체 취소 입력 검증 (WorkCancellationAllInput)")
class WorkCancellationAllInputTest {
	private static final String V = "a".repeat(64);
	private static WorkCancellationAllRequest body(String version, String reason, String weather, String detail) {
		return new WorkCancellationAllRequest(version, reason, weather, detail);
	}
	private static void invalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(WorkCancellationAllException.class, e -> {
			assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
			assertThat(e.code()).isEqualTo("INVALID_REQUEST");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"1", "201", "9223372036854775807"})
	@DisplayName("경로 ID: 1·Long.MAX_VALUE 허용")
	void validIds(String value) { assertThat(WorkCancellationAllInput.id(value)).isEqualTo(Long.parseLong(value)); }

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"0", "-1", "+1", "01", " 1", "1 ", "1.0", "1e2", "abc", "9223372036854775808", "１", "0x1"})
	@DisplayName("경로 ID: 누락·0·음수·부호·선행 0·공백·소수·지수·문자열·범위 초과·전각 거절")
	void invalidIds(String value) { invalid(() -> WorkCancellationAllInput.id(value)); }

	@Test
	@DisplayName("요청 키: UUID v4 허용, 대소문자는 소문자로 정규화")
	void requestKeyNormalized() {
		assertThat(WorkCancellationAllInput.requestKey("550e8400-e29b-41d4-a716-446655440000")).isEqualTo("550e8400-e29b-41d4-a716-446655440000");
		assertThat(WorkCancellationAllInput.requestKey("550E8400-E29B-41D4-A716-446655440000")).isEqualTo("550e8400-e29b-41d4-a716-446655440000");
		assertThat(WorkCancellationAllInput.requestKey("550e8400-e29b-41d4-B716-446655440000")).isEqualTo("550e8400-e29b-41d4-b716-446655440000");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "550e8400-e29b-41d4-a716-44665544000", "550e8400-e29b-41d4-a716-4466554400000",
		"550e8400-e29b-11d4-a716-446655440000", "550e8400-e29b-51d4-a716-446655440000", "550e8400-e29b-41d4-c716-446655440000",
		"550e8400-e29b-41d4-7716-446655440000", "00000000-0000-0000-0000-000000000000", "550e8400e29b41d4a716446655440000",
		"{550e8400-e29b-41d4-a716-446655440000}", " 550e8400-e29b-41d4-a716-446655440000", "550e8400-e29b-41d4-a716-446655440000 ",
		"550e8400-e29b-41d4-a716-446655440000,550e8400-e29b-41d4-a716-446655440001", "g50e8400-e29b-41d4-a716-446655440000"})
	@DisplayName("요청 키: 누락·공백·길이·v1/v5·잘못된 variant·하이픈 없음·중괄호·앞뒤 공백·쉼표 연결·16진수 외 거절")
	void invalidKeys(String value) { invalid(() -> WorkCancellationAllInput.requestKey(value)); }

	@Test
	@DisplayName("명단 확인값: 64자 16진수(대문자 포함) 허용 후 소문자")
	void targetsVersion() {
		assertThat(WorkCancellationAllInput.request(body("ABCDEF" + "0".repeat(58), "OTHER", null, null)).expectedTargetsVersion())
			.isEqualTo("abcdef" + "0".repeat(58));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"a", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
		"gaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", " aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
	@DisplayName("명단 확인값: 누락·63자·65자·16진수 외·공백 거절")
	void invalidTargetsVersion(String value) { invalid(() -> WorkCancellationAllInput.request(body(value, "OTHER", null, null))); }

	@ParameterizedTest
	@EnumSource(WeatherReason.class)
	@DisplayName("WEATHER + 네 기상 세부 사유 허용")
	void weather(WeatherReason weather) {
		var input = WorkCancellationAllInput.request(body(V, "WEATHER", weather.name(), null));
		assertThat(input.reason()).isEqualTo(Reason.WEATHER);
		assertThat(input.weather()).isEqualTo(weather);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"rain", "SNOW", " RAIN"})
	@DisplayName("WEATHER인데 기상 세부 사유 누락·빈 값·잘못된 값이면 400")
	void weatherRequired(String weather) { invalid(() -> WorkCancellationAllInput.request(body(V, "WEATHER", weather, null))); }

	@ParameterizedTest
	@ValueSource(strings = {"FARM_CIRCUMSTANCES", "OTHER"})
	@DisplayName("기상 외 사유는 기상 세부 사유 생략만 허용")
	void nonWeather(String reason) {
		assertThat(WorkCancellationAllInput.request(body(V, reason, null, null)).weather()).isNull();
		for (var weather : WeatherReason.values()) invalid(() -> WorkCancellationAllInput.request(body(V, reason, weather.name(), null)));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"weather", "UNKNOWN", " OTHER", "CANCELLED"})
	@DisplayName("사유 누락·대소문자·공백·허용 외 값 400")
	void invalidReason(String reason) { invalid(() -> WorkCancellationAllInput.request(body(V, reason, null, null))); }

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\t\n", "　", "   "})
	@DisplayName("설명 생략·빈 값·유니코드 공백뿐이면 null")
	void blankDetail(String detail) { assertThat(WorkCancellationAllInput.request(body(V, "OTHER", null, detail)).detail()).isNull(); }

	@Test
	@DisplayName("설명: 앞뒤만 제거, 500 코드 포인트 허용·501 거절, 이모지·멀티바이트·공백 경계")
	void detailLength() {
		assertThat(WorkCancellationAllInput.request(body(V, "OTHER", null, " 　가  나\n다\t ")).detail()).isEqualTo("가  나\n다");
		String emoji = "🌧";
		assertThat(WorkCancellationAllInput.request(body(V, "OTHER", null, "　" + emoji.repeat(500) + " ")).detail()).isEqualTo(emoji.repeat(500));
		invalid(() -> WorkCancellationAllInput.request(body(V, "OTHER", null, emoji.repeat(501))));
		assertThat(WorkCancellationAllInput.request(body(V, "OTHER", null, "한".repeat(500))).detail()).hasSize(500);
		invalid(() -> WorkCancellationAllInput.request(body(V, "OTHER", null, "한".repeat(501))));
		String mixed = "a".repeat(499) + emoji;
		assertThat(mixed.length()).isEqualTo(501);
		assertThat(WorkCancellationAllInput.request(body(V, "OTHER", null, mixed)).detail()).isEqualTo(mixed);
	}

	@Test
	@DisplayName("요청 null은 400")
	void nullRequest() { invalid(() -> WorkCancellationAllInput.request(null)); }

	@Test
	@DisplayName("요청 지문: 정규화 후 같은 요청은 같은 값, 공고·일정·확인값·사유·설명이 다르면 다른 값, 구분자 충돌 없음")
	void fingerprint() {
		var base = WorkCancellationAllInput.request(body(V, "WEATHER", "RAIN", " 강수 "));
		var same = WorkCancellationAllInput.request(body(V.toUpperCase(), "WEATHER", "RAIN", "강수"));
		String f = WorkCancellationAllInput.fingerprint(101, 201, base);
		assertThat(f).matches("[0-9a-f]{64}");
		assertThat(WorkCancellationAllInput.fingerprint(101, 201, same)).isEqualTo(f);
		assertThat(WorkCancellationAllInput.fingerprint(102, 201, base)).isNotEqualTo(f);
		assertThat(WorkCancellationAllInput.fingerprint(101, 202, base)).isNotEqualTo(f);
		assertThat(WorkCancellationAllInput.fingerprint(101, 201, WorkCancellationAllInput.request(body("b".repeat(64), "WEATHER", "RAIN", "강수")))).isNotEqualTo(f);
		assertThat(WorkCancellationAllInput.fingerprint(101, 201, WorkCancellationAllInput.request(body(V, "WEATHER", "WIND", "강수")))).isNotEqualTo(f);
		assertThat(WorkCancellationAllInput.fingerprint(101, 201, WorkCancellationAllInput.request(body(V, "OTHER", null, "강수")))).isNotEqualTo(f);
		assertThat(WorkCancellationAllInput.fingerprint(101, 201, WorkCancellationAllInput.request(body(V, "WEATHER", "RAIN", "강수!")))).isNotEqualTo(f);
		assertThat(WorkCancellationAllInput.fingerprint(101, 201, WorkCancellationAllInput.request(body(V, "WEATHER", "RAIN", null)))).isNotEqualTo(f);
		// 설명 안에 구분 문자가 들어가도 다른 필드 조합과 충돌하지 않음
		var a = new StringBuilder(); WorkCancellationAllInput.part(a, "1:2"); WorkCancellationAllInput.part(a, "3");
		var b = new StringBuilder(); WorkCancellationAllInput.part(b, "1"); WorkCancellationAllInput.part(b, "2:3");
		assertThat(WorkCancellationAllInput.hash(a)).isNotEqualTo(WorkCancellationAllInput.hash(b));
		var nul = new StringBuilder(); WorkCancellationAllInput.part(nul, null);
		var dash = new StringBuilder(); WorkCancellationAllInput.part(dash, "-1:");
		assertThat(WorkCancellationAllInput.hash(nul)).isNotEqualTo(WorkCancellationAllInput.hash(dash));
	}
}
