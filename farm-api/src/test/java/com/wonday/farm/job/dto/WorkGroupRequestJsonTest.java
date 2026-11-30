package com.wonday.farm.job.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.wonday.farm.job.testsupport.JobPostingRequests;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

// 공고 등록·작업군 수정 요청의 JSON 역직렬화(StrictWorkGroup/Long/IntegerDeserializer)와 Bean Validation을
// Spring 없이 실제 Jackson·Hibernate Validator로 확인한다. HTTP 400 응답 변환은 *ApiTest에서 따로 본다.
@DisplayName("작업군 요청 JSON·입력 검증")
class WorkGroupRequestJsonTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

	private static Set<String> violations(Object request) {
		return VALIDATOR.validate(request).stream().map(ConstraintViolation::getPropertyPath).map(Object::toString)
			.collect(Collectors.toSet());
	}

	@Nested
	@DisplayName("공고 등록 workGroupId")
	class Create {
		private CreateJobPostingRequest read(String workGroupJson) {
			Map<String, Object> body = JobPostingRequests.valid();
			body.remove("workGroupId");
			String json = JobPostingRequests.json(body);
			if (workGroupJson != null) json = json.substring(0, json.length() - 1) + ",\"workGroupId\":" + workGroupJson + "}";
			return JSON.readValue(json, CreateJobPostingRequest.class);
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {"OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
			"FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"})
		@DisplayName("여섯 허용값을 그대로 읽고 다른 조건(작목·작업 코드·좌표)도 유지, 위반 없음")
		void allowed(String value) {
			var request = read("\"" + value + "\"");
			assertThat(request.workGroupId()).isEqualTo(value);
			assertThat(request.cropCode()).isEqualTo(JobPostingRequests.CROP_CODE);
			assertThat(request.workTypeCode()).isEqualTo(JobPostingRequests.WORK_TYPE_CODE);
			assertThat(request.latitude()).isEqualByComparingTo("37.123456");
			assertThat(request.longitude()).isEqualByComparingTo("127.123456");
			assertThat(violations(request)).isEmpty();
		}

		@Test
		@DisplayName("누락·null은 null로 읽히고 workGroupId 위반")
		void missingOrNull() {
			assertThat(read(null).workGroupId()).isNull();
			assertThat(violations(read(null))).containsExactly("workGroupId");
			assertThat(violations(read("null"))).containsExactly("workGroupId");
		}

		@ParameterizedTest(name = "[{0}]")
		@ValueSource(strings = {"", " ", "open_field_harvest", " OPEN_FIELD_HARVEST", "OPEN_FIELD_HARVEST ", "UNKNOWN", "OPEN_FIELD"})
		@DisplayName("빈 문자열·공백·소문자·앞뒤 공백·허용값 외는 보정 없이 그대로 읽히고 workGroupId 위반")
		void invalidString(String value) {
			var request = read(JSON.writeValueAsString(value));
			assertThat(request.workGroupId()).isEqualTo(value);
			assertThat(violations(request)).containsExactly("workGroupId");
		}

		@ParameterizedTest(name = "workGroupId={0}")
		@ValueSource(strings = {"1", "0", "1.5", "true", "false", "[\"OPEN_FIELD_HARVEST\"]", "{}", "{\"id\":\"OPEN_FIELD_HARVEST\"}"})
		@DisplayName("숫자·boolean·배열·객체는 역직렬화 단계에서 거절(문자열로 변환하지 않음)")
		void nonStringRejected(String value) {
			assertThatThrownBy(() -> read(value)).isInstanceOf(tools.jackson.core.JacksonException.class);
		}
	}

	@Nested
	@DisplayName("작업군 수정 요청")
	class Update {
		private static final String SCHEDULES = "[{\"workScheduleId\":11,\"termsVersion\":2},{\"workScheduleId\":12,\"termsVersion\":1}]";

		private static UpdateWorkGroupRequest read(String json) { return JSON.readValue(json, UpdateWorkGroupRequest.class); }
		private static String body(String workGroup, String schedules) {
			return "{\"workGroupId\":" + workGroup + ",\"expectedSchedules\":" + schedules + "}";
		}

		@Test
		@DisplayName("정상 본문: 작업군과 전체 일정 ID·버전을 그대로 읽고 위반 없음")
		void valid() {
			var request = read(body("\"FACILITY_HARVEST\"", SCHEDULES));
			assertThat(request.workGroupId()).isEqualTo("FACILITY_HARVEST");
			assertThat(request.expectedSchedules()).containsExactly(
				new UpdateWorkGroupRequest.ExpectedSchedule(11L, 2), new UpdateWorkGroupRequest.ExpectedSchedule(12L, 1));
			assertThat(violations(request)).isEmpty();
		}

		@ParameterizedTest(name = "workGroupId={0}")
		@ValueSource(strings = {"null", "\"\"", "\" \"", "\"facility_harvest\"", "\" FACILITY_HARVEST\"", "\"UNKNOWN\""})
		@DisplayName("작업군 null·빈 값·공백·소문자·앞뒤 공백·허용값 외 → workGroupId 위반")
		void invalidWorkGroup(String value) {
			assertThat(violations(read(body(value, SCHEDULES)))).containsExactly("workGroupId");
		}

		@Test
		@DisplayName("작업군 누락 → workGroupId 위반")
		void missingWorkGroup() {
			assertThat(violations(read("{\"expectedSchedules\":" + SCHEDULES + "}"))).containsExactly("workGroupId");
		}

		@ParameterizedTest(name = "workGroupId={0}")
		@ValueSource(strings = {"7", "true", "[\"FACILITY_HARVEST\"]", "{}"})
		@DisplayName("작업군 문자열 외 JSON 값은 역직렬화 거절")
		void nonStringWorkGroup(String value) {
			assertThatThrownBy(() -> read(body(value, SCHEDULES))).isInstanceOf(tools.jackson.core.JacksonException.class);
		}

		@Test
		@DisplayName("expectedSchedules 누락·null·빈 목록·null 요소 → expectedSchedules 위반")
		void invalidList() {
			assertThat(violations(read("{\"workGroupId\":\"FACILITY_HARVEST\"}"))).containsExactly("expectedSchedules");
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "null")))).containsExactly("expectedSchedules");
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "[]")))).containsExactly("expectedSchedules");
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "[null]")))).containsExactly("expectedSchedules[0].<list element>");
		}

		@Test
		@DisplayName("일정 ID·버전 누락·0·음수 → 해당 요소 필드 위반")
		void invalidItem() {
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "[{\"termsVersion\":1}]"))))
				.containsExactly("expectedSchedules[0].workScheduleId");
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "[{\"workScheduleId\":0,\"termsVersion\":1}]"))))
				.containsExactly("expectedSchedules[0].workScheduleId");
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "[{\"workScheduleId\":-1,\"termsVersion\":1}]"))))
				.containsExactly("expectedSchedules[0].workScheduleId");
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "[{\"workScheduleId\":11}]"))))
				.containsExactly("expectedSchedules[0].termsVersion");
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "[{\"workScheduleId\":11,\"termsVersion\":0}]"))))
				.containsExactly("expectedSchedules[0].termsVersion");
			assertThat(violations(read(body("\"FACILITY_HARVEST\"", "[{\"workScheduleId\":11,\"termsVersion\":-3}]"))))
				.containsExactly("expectedSchedules[0].termsVersion");
		}

		@ParameterizedTest(name = "item={0}")
		@ValueSource(strings = {"{\"workScheduleId\":\"11\",\"termsVersion\":1}", "{\"workScheduleId\":11.5,\"termsVersion\":1}",
			"{\"workScheduleId\":true,\"termsVersion\":1}", "{\"workScheduleId\":11,\"termsVersion\":\"1\"}",
			"{\"workScheduleId\":11,\"termsVersion\":1.0}", "{\"workScheduleId\":11,\"termsVersion\":2147483648}",
			"{\"workScheduleId\":9223372036854775808,\"termsVersion\":1}"})
		@DisplayName("일정 ID·버전의 문자열·소수·boolean·범위 초과는 역직렬화 거절")
		void nonIntegerItem(String item) {
			assertThatThrownBy(() -> read(body("\"FACILITY_HARVEST\"", "[" + item + "]")))
				.isInstanceOf(tools.jackson.core.JacksonException.class);
		}
	}
}
