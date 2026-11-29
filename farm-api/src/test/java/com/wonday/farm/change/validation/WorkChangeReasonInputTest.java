package com.wonday.farm.change.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wonday.farm.change.dto.WorkChangeReasonRequest;
import com.wonday.farm.change.entity.WorkChange.Reason;
import com.wonday.farm.change.entity.WorkChange.WeatherReason;
import com.wonday.farm.change.exception.WorkChangeReasonException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

// 순수 입력 검증. Spring·DB 없음.
@DisplayName("CHANGE-04 사유 보완 입력 검증 (WorkChangeReasonInput)")
class WorkChangeReasonInputTest {
	private static WorkChangeReasonRequest body(String version, String reason, String weather, String detail) {
		return new WorkChangeReasonRequest(version, reason, weather, detail);
	}
	private static void invalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(WorkChangeReasonException.class, e -> {
			assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
			assertThat(e.code()).isEqualTo("INVALID_REQUEST");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"1", "2", "10", "9223372036854775807"})
	@DisplayName("ID: 최소 1·Long.MAX_VALUE 포함 정상값")
	void validIds(String value) {
		assertThat(WorkChangeReasonInput.id(value)).isEqualTo(Long.parseLong(value));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"0", "00", "-1", "-0", "+1", "01", "007", " 1", "1 ", "\t1", "1\n", "1.0", "1.", "1e3", "1E3", "0x1",
		"9223372036854775808", "99999999999999999999", "１", "١", "abc", "1_000", "1,000"})
	@DisplayName("ID: 누락·0·음수·부호·선행 0·공백·소수·지수·범위 초과·비ASCII 숫자 거절")
	void invalidIds(String value) {
		invalid(() -> WorkChangeReasonInput.id(value));
	}

	@ParameterizedTest
	@ValueSource(strings = {"1", "3", "9223372036854775807"})
	@DisplayName("버전: 문자열 양수·Long.MAX_VALUE 허용")
	void validVersions(String value) {
		assertThat(WorkChangeReasonInput.request(body(value, "OTHER", null, null)).expectedVersion()).isEqualTo(Long.parseLong(value));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"0", "-1", "01", " 3", "3 ", "3.0", "3e0", "9223372036854775808", "+3"})
	@DisplayName("버전: 누락·0·음수·선행 0·공백·소수·지수·범위 초과 거절")
	void invalidVersions(String value) {
		invalid(() -> WorkChangeReasonInput.request(body(value, "OTHER", null, null)));
	}

	@Test
	@DisplayName("요청 자체 null은 400")
	void nullRequest() {
		invalid(() -> WorkChangeReasonInput.request(null));
	}

	@ParameterizedTest
	@EnumSource(WeatherReason.class)
	@DisplayName("WEATHER + RAIN/WIND/HEAT/OTHER 허용")
	void weatherWithDetail(WeatherReason weather) {
		var input = WorkChangeReasonInput.request(body("3", "WEATHER", weather.name(), "설명"));
		assertThat(input.reason()).isEqualTo(Reason.WEATHER);
		assertThat(input.weather()).isEqualTo(weather);
		assertThat(input.detail()).isEqualTo("설명");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"rain", "SNOW", " RAIN", "RAIN "})
	@DisplayName("WEATHER인데 기상 세부 사유 누락·빈 값·알 수 없음·대소문자·공백은 400")
	void weatherRequiresKnownDetail(String weather) {
		invalid(() -> WorkChangeReasonInput.request(body("3", "WEATHER", weather, null)));
	}

	@ParameterizedTest
	@ValueSource(strings = {"FARM_CIRCUMSTANCES", "OTHER"})
	@DisplayName("비기상 사유는 기상 세부 사유 생략/null만 허용, 값이 있으면 400")
	void nonWeather(String reason) {
		var input = WorkChangeReasonInput.request(body("3", reason, null, null));
		assertThat(input.reason()).isEqualTo(Reason.valueOf(reason));
		assertThat(input.weather()).isNull();
		for (var weather : WeatherReason.values()) invalid(() -> WorkChangeReasonInput.request(body("3", reason, weather.name(), null)));
		invalid(() -> WorkChangeReasonInput.request(body("3", reason, "", null)));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"weather", "Weather", "UNKNOWN", " OTHER", "OTHER ", "CANCELLED"})
	@DisplayName("사유 누락·빈 값·대소문자·공백·알 수 없음은 400")
	void unknownReason(String reason) {
		invalid(() -> WorkChangeReasonInput.request(body("3", reason, null, null)));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "   ", "\t\n\r", "　", " ", "   ", " 　 \n "})
	@DisplayName("설명 생략·null·빈 문자열·유니코드 공백뿐이면 null (기존 설명 삭제)")
	void blankDetailIsNull(String detail) {
		assertThat(WorkChangeReasonInput.request(body("3", "OTHER", null, detail)).detail()).isNull();
	}

	@Test
	@DisplayName("앞뒤 유니코드 공백만 제거, 내부 공백·줄바꿈·탭 유지")
	void trimsOnlyEdges() {
		var input = WorkChangeReasonInput.request(body("3", "OTHER", null, "　\n  강풍  확인\n\n둘째 줄\t끝  \t"));
		assertThat(input.detail()).isEqualTo("강풍  확인\n\n둘째 줄\t끝");
	}

	@Test
	@DisplayName("정규화 후 500 코드 포인트 허용·501 거절, 앞뒤 공백은 길이에서 제외")
	void codePointLimit() {
		String five = "가".repeat(500);
		assertThat(WorkChangeReasonInput.request(body("3", "OTHER", null, "  \n" + five + "　 ")).detail()).isEqualTo(five);
		invalid(() -> WorkChangeReasonInput.request(body("3", "OTHER", null, five + "나")));
	}

	@Test
	@DisplayName("보조 평면 문자: 이모지 500개(UTF-16 1000) 허용, 501개 거절, 499+이모지 1개 허용")
	void supplementaryCharacters() {
		String emoji = "🌧"; // 🌧
		String five = emoji.repeat(500);
		assertThat(five.length()).isEqualTo(1000);
		assertThat(WorkChangeReasonInput.request(body("3", "OTHER", null, five)).detail()).isEqualTo(five);
		invalid(() -> WorkChangeReasonInput.request(body("3", "OTHER", null, five + emoji)));
		String mixed = "a".repeat(499) + emoji;
		assertThat(mixed.length()).isEqualTo(501);
		assertThat(WorkChangeReasonInput.request(body("3", "OTHER", null, mixed)).detail()).isEqualTo(mixed);
	}

	@Test
	@DisplayName("길이 초과 오류도 WorkChangeReasonException 400 INVALID_REQUEST로 변환")
	void tooLongIsReasonException() {
		assertThatThrownBy(() -> WorkChangeReasonInput.request(body("3", "OTHER", null, "x".repeat(501))))
			.isExactlyInstanceOf(WorkChangeReasonException.class)
			.satisfies(e -> assertThat(((WorkChangeReasonException) e).status()).isEqualTo(HttpStatus.BAD_REQUEST));
	}

	@Test
	@DisplayName("검증 순서와 무관하게 잘못된 버전이 있으면 정상 사유여도 400")
	void versionCheckedEvenWithValidReason() {
		invalid(() -> WorkChangeReasonInput.request(body("0", "WEATHER", "RAIN", "설명")));
	}
}
