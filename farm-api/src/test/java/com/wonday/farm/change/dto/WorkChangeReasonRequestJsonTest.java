package com.wonday.farm.change.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.List;

import com.wonday.farm.change.entity.WorkChange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

// 요청 DTO + WorkChangeReasonStringDeserializer, 응답 DTO 직렬화. 기본 JsonMapper이며 Boot 구성 JsonMapper와 같다고 증명하지 않는다.
@DisplayName("CHANGE-04 사유 보완 요청·결과 응답 JSON")
class WorkChangeReasonRequestJsonTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final List<String> FIELDS = List.of("expectedSourceVersion", "reasonCode", "weatherReasonCode", "reasonDetail");

	private static WorkChangeReasonRequest read(String json) { return JSON.readValue(json, WorkChangeReasonRequest.class); }
	private static String with(String field, String rawValue) {
		var parts = new StringBuilder("{");
		var base = List.of("\"3\"", "\"WEATHER\"", "\"RAIN\"", "\"설명\"");
		for (int i = 0; i < FIELDS.size(); i++) {
			if (i > 0) parts.append(',');
			parts.append('"').append(FIELDS.get(i)).append("\":").append(FIELDS.get(i).equals(field) ? rawValue : base.get(i));
		}
		return parts.append('}').toString();
	}

	@Test
	@DisplayName("규격 예시 요청: 문자열 그대로 읽고 설명 공백은 DTO에서 보존(정규화는 입력 검증 단계)")
	void example() {
		var request = read("{\"expectedSourceVersion\":\"3\",\"reasonCode\":\"WEATHER\",\"weatherReasonCode\":\"WIND\","
			+ "\"reasonDetail\":\"  현장 확인 결과 강풍으로 작업 취소 \"}");
		assertThat(request).isEqualTo(new WorkChangeReasonRequest("3", "WEATHER", "WIND", "  현장 확인 결과 강풍으로 작업 취소 "));
	}

	@ParameterizedTest
	@ValueSource(strings = {"3", "0", "-1", "3.0", "3e0", "true", "false", "[\"3\"]", "[]", "{}", "{\"v\":\"3\"}", "9223372036854775808"})
	@DisplayName("모든 필드: 숫자·불리언·배열·객체를 문자열로 강제 변환하지 않고 거절")
	void nonStringRejectedForEveryField(String raw) {
		for (var field : FIELDS) {
			assertThatThrownBy(() -> read(with(field, raw))).as(field + "=" + raw).isInstanceOf(JacksonException.class);
		}
	}

	@Test
	@DisplayName("명시적 null은 null로 읽음 (필수 여부는 입력 검증 단계)")
	void explicitNull() {
		for (var field : FIELDS) {
			var request = read(with(field, "null"));
			var values = List.of(String.valueOf(request.expectedSourceVersion()), String.valueOf(request.reasonCode()),
				String.valueOf(request.weatherReasonCode()), String.valueOf(request.reasonDetail()));
			assertThat(values.get(FIELDS.indexOf(field))).as(field).isEqualTo("null");
		}
	}

	@Test
	@DisplayName("생략 필드는 null, 빈 객체는 모두 null")
	void missingFields() {
		assertThat(read("{}")).isEqualTo(new WorkChangeReasonRequest(null, null, null, null));
		assertThat(read("{\"expectedSourceVersion\":\"2\",\"reasonCode\":\"OTHER\"}"))
			.isEqualTo(new WorkChangeReasonRequest("2", "OTHER", null, null));
	}

	@Test
	@DisplayName("문자열 안의 숫자·공백·이모지·줄바꿈은 원문 그대로 (검증은 다음 단계)")
	void stringsKeptVerbatim() {
		var request = read("{\"expectedSourceVersion\":\" 03 \",\"reasonCode\":\"weather\",\"reasonDetail\":\"a\\n\\u3000🌧\"}");
		assertThat(request.expectedSourceVersion()).isEqualTo(" 03 ");
		assertThat(request.reasonCode()).isEqualTo("weather");
		assertThat(request.reasonDetail()).isEqualTo("a\n　🌧");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "[]", "\"3\"", "3", "null", "{", "{\"expectedSourceVersion\":\"3\""})
	@DisplayName("객체가 아니거나 깨진 JSON 본문")
	void malformed(String json) {
		if (json.equals("null")) {
			assertThat(read(json)).isNull();
			return;
		}
		assertThatThrownBy(() -> read(json)).isInstanceOf(JacksonException.class);
	}

	@Test
	@DisplayName("응답: 오프셋 유지 문자열 시각, 문자열 sourceVersion, null 휴게·설명도 필드로 포함")
	void responseSerialization() {
		var response = new WorkChangeResultResponse(7001L, "GMT+9",
			OffsetDateTime.parse("2026-12-01T09:00:00+09:00"), OffsetDateTime.parse("2026-12-01T17:00:00+09:00"), null, null,
			9001L, WorkChange.Type.CANCELLED, WorkChange.Reason.WEATHER, WorkChange.WeatherReason.RAIN, null,
			OffsetDateTime.parse("2026-12-01T07:00:00.123456+09:00"), OffsetDateTime.parse("2026-12-01T07:00:00+09:00"),
			OffsetDateTime.parse("2026-12-01T07:20:00.000001+09:00"), "3");
		var tree = JSON.readTree(JSON.writeValueAsString(response));
		assertThat(tree.propertyNames()).containsExactlyInAnyOrder("assignmentId", "agreedTimeZone", "agreedStartAt", "agreedEndAt",
			"agreedBreakStartAt", "agreedBreakEndAt", "changeId", "changeType", "reasonCode", "weatherReasonCode", "reasonDetail",
			"effectiveAt", "recordedAt", "updatedAt", "sourceVersion");
		assertThat(tree.get("sourceVersion").isString()).isTrue();
		assertThat(tree.get("sourceVersion").asString()).isEqualTo("3");
		assertThat(tree.get("assignmentId").asLong()).isEqualTo(7001L);
		assertThat(tree.get("agreedBreakStartAt").isNull()).isTrue();
		assertThat(tree.get("agreedBreakEndAt").isNull()).isTrue();
		assertThat(tree.get("reasonDetail").isNull()).isTrue();
		assertThat(tree.get("changeType").asString()).isEqualTo("CANCELLED");
		for (var key : List.of("agreedStartAt", "agreedEndAt", "effectiveAt", "recordedAt", "updatedAt")) {
			assertThat(tree.get(key).isString()).as(key).isTrue();
			assertThat(tree.get(key).asString()).as(key).endsWith("+09:00");
		}
		assertThat(OffsetDateTime.parse(tree.get("effectiveAt").asString())).isEqualTo(OffsetDateTime.parse("2026-12-01T07:00:00.123456+09:00"));
		assertThat(tree.get("updatedAt").asString()).isEqualTo("2026-12-01T07:20:00.000001+09:00");
		assertThat(OffsetDateTime.parse(tree.get("agreedStartAt").asString())).isEqualTo(OffsetDateTime.parse("2026-12-01T09:00:00+09:00"));
	}
}
