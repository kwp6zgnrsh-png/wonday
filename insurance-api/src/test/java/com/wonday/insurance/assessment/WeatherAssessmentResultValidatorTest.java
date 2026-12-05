package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
@DisplayName("기상 계산 결과 Validator 단위 테스트")
class WeatherAssessmentResultValidatorTest {

	private static final String REQUEST_ID = "abcdef01-2345-4678-9abc-0123456789ab";

	private static final String MODEL_VERSION = "FrozenECOD_training_frozen_v1";

	private ObjectMapper objectMapper;
	private WeatherAssessmentJson json;
	private WeatherAssessmentResultValidator validator;

	@BeforeEach
	void setUp() {
		objectMapper = JsonMapper.builder().build();
		json = new WeatherAssessmentJson(objectMapper);
		validator = new WeatherAssessmentResultValidator();
	}

	@ParameterizedTest(name = "대상 지수={0}")
	@EnumSource(TargetIndex.class)
	@DisplayName("요청과 일치하는 R1·R2 계산 결과를 허용한다")
	void acceptCalculatedResult(TargetIndex target) {
		WeatherAssessmentJob job = job(target);
		ObjectNode body = validBody(target);

		ReceivedWeatherAssessmentResult received = received(body);

		assertThatCode(() -> validator.validate(job, received)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("관측 부족으로 보류된 결과도 기록할 수 있다")
	void acceptPendingResult() {
		WeatherAssessmentJob job = job(TargetIndex.R1);
		ObjectNode body = validBody(TargetIndex.R1);

		body.put("status", "PENDING");
		body.putNull("score");
		body.put("reason", "INSUFFICIENT_WEATHER");

		ObjectNode components = child(body, "component_scores");
		components.putNull("S_R");
		components.putNull("S_W");
		components.putNull("S_AI1");

		ObjectNode quality = child(body, "data_quality");
		quality.putArray("missing_features").add("work_rain_mm");
		quality.put("hold_reason", "INSUFFICIENT_WEATHER");
		quality.put("work_rain_valid_intervals", 0);
		quality.put("prior_rain_valid_intervals", 0);
		quality.put("work_wind_valid_intervals", 0);

		ReceivedWeatherAssessmentResult received = received(body);

		assertThatCode(() -> validator.validate(job, received)).doesNotThrowAnyException();
	}

	@ParameterizedTest(name = "상태={0}")
	@EnumSource(value = ResultStatus.class, names = {"REJECTED", "FAILED"})
	@DisplayName("거절·실패 결과에는 계산 상세 정보가 없어도 된다")
	void acceptTerminalResultWithoutDetails(ResultStatus status) {
		WeatherAssessmentJob job = job(TargetIndex.R1);
		ObjectNode body = validBody(TargetIndex.R1);

		body.put("status", status.name());
		body.putNull("score");
		body.put("reason", "WORKER_PROCESSING_FAILED");

		body.remove("model_reference");
		body.remove("component_scores");
		body.remove("data_quality");

		ReceivedWeatherAssessmentResult received = received(body);

		assertThatCode(() -> validator.validate(job, received)).doesNotThrowAnyException();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("mismatchedResults")
	@DisplayName("저장된 요청과 식별값이 다른 결과를 거절한다")
	void rejectMismatchedResult(String description, Consumer<ObjectNode> change) {
		ObjectNode body = validBody(TargetIndex.R1);
		change.accept(body);

		assertRejected(job(TargetIndex.R1), received(body), "ASSESSMENT_RESULT_MISMATCH");
	}

	static Stream<Arguments> mismatchedResults() {
		return Stream.of(change("다른 요청 ID", body -> body.put("request_id", "11111111-2222-4333-8444-555555555555")),
			change("다른 청구 ID", body -> body.put("claim_case_id", 456)),
			change("다른 대상 지수", body -> body.put("target_index", "R2")));
	}

	@Test
	@DisplayName("요청 당시 모델 버전과 다른 알고리즘을 거절한다")
	void rejectDifferentModelVersion() {
		ObjectNode body = validBody(TargetIndex.R1);

		child(body, "model_reference").put("algorithm", "FrozenECOD_training_frozen_v2");

		assertRejected(job(TargetIndex.R1), received(body), "ASSESSMENT_MODEL_MISMATCH");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidDetails")
	@DisplayName("모델 참조·구성 점수·관측 품질의 잘못된 값을 거절한다")
	void rejectInvalidDetails(String description, Consumer<ObjectNode> change) {
		ObjectNode body = validBody(TargetIndex.R1);
		change.accept(body);

		assertRejected(job(TargetIndex.R1), received(body), "INVALID_ASSESSMENT_RESULT");
	}

	static Stream<Arguments> invalidDetails() {
		return Stream.of(change("모델 참조 누락", body -> body.remove("model_reference")),
			change("모델 해시 길이 오류", body -> child(body, "model_reference").put("model_manifest_sha256", "abc")),
			change("가중치 해시가 소문자 16진수가 아님",
				body -> child(body, "model_reference").put("weights_sha256", "G".repeat(64))),
			change("계산 기준 버전 누락", body -> child(body, "model_reference").remove("threshold_reference_version")),
			change("빈 정책 버전", body -> child(body, "model_reference").put("decision_policy_version", " ")),
			change("정책 버전 길이 초과",
				body -> child(body, "model_reference").put("decision_policy_version", "a".repeat(65))),
			change("구성 점수 객체 누락", body -> body.remove("component_scores")),
			change("R1 구성 점수 필드 누락", body -> child(body, "component_scores").remove("S_AI1")),
			change("구성 점수가 문자열", body -> child(body, "component_scores").put("S_R", "50")),
			change("구성 점수가 음수", body -> child(body, "component_scores").put("S_W", -1)),
			change("구성 점수가 100 초과", body -> child(body, "component_scores").put("S_AI1", 101)),
			change("관측 품질 누락", body -> body.remove("data_quality")),
			change("누락 특성 목록이 배열이 아님", body -> child(body, "data_quality").put("missing_features", "work_rain_mm")),
			change("누락 특성 이름이 빈 문자열", body -> child(body, "data_quality").putArray("missing_features").add(" ")),
			change("보류 사유 필드 누락", body -> child(body, "data_quality").remove("hold_reason")),
			change("보류 사유가 숫자", body -> child(body, "data_quality").put("hold_reason", 1)),
			change("기대 관측 구간이 54가 아님", body -> child(body, "data_quality").put("work_expected_intervals", 53)),
			change("관측 수가 문자열", body -> child(body, "data_quality").put("work_wind_valid_intervals", "54")),
			change("관측 수가 소수", body -> child(body, "data_quality").put("work_heat_valid_intervals", 54.0)),
			change("근로 관측 수가 음수", body -> child(body, "data_quality").put("work_rain_valid_intervals", -1)),
			change("근로 관측 수가 54 초과", body -> child(body, "data_quality").put("work_temperature_valid_intervals", 55)),
			change("전일 관측 수가 144 초과", body -> child(body, "data_quality").put("prior_rain_valid_intervals", 145)),
			change("관측 수 필드 누락", body -> child(body, "data_quality").remove("work_humidity_valid_intervals")));
	}

	@Test
	@DisplayName("R2 결과에 R1 구성 점수만 있으면 거절한다")
	void rejectWrongComponentSetForR2() {
		ObjectNode body = validBody(TargetIndex.R2);

		ObjectNode components = body.putObject("component_scores");
		components.put("S_R", 50);
		components.put("S_W", 50);
		components.put("S_AI1", 50);

		assertRejected(job(TargetIndex.R2), received(body), "INVALID_ASSESSMENT_RESULT");
	}

	@Test
	@DisplayName("구성 점수의 0과 100 및 null을 허용한다")
	void acceptComponentBoundariesAndNull() {
		ObjectNode body = validBody(TargetIndex.R1);

		ObjectNode components = child(body, "component_scores");
		components.put("S_R", 0);
		components.put("S_W", 100);
		components.putNull("S_AI1");

		ReceivedWeatherAssessmentResult received = received(body);

		assertThatCode(() -> validator.validate(job(TargetIndex.R1), received)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("관측 누락 정보는 결과와 함께 보관할 수 있다")
	void acceptMissingFeaturesForLaterApprovalCheck() {
		ObjectNode body = validBody(TargetIndex.R1);

		child(body, "data_quality").putArray("missing_features").add("work_rain_mm");

		ReceivedWeatherAssessmentResult received = received(body);

		assertThatCode(() -> validator.validate(job(TargetIndex.R1), received)).doesNotThrowAnyException();
	}

	private WeatherAssessmentJob job(TargetIndex target) {
		String payload = "{}";

		return WeatherAssessmentJob.requested(123L, REQUEST_ID, MODEL_VERSION, target, payload,
			json.fingerprint(payload), LocalDateTime.of(2026, 12, 5, 0, 0));
	}

	private ObjectNode validBody(TargetIndex target) {
		ObjectNode body = objectMapper.createObjectNode();

		body.put("request_id", REQUEST_ID);
		body.put("claim_case_id", 123L);
		body.put("target_index", target.name());
		body.put("status", "CALCULATED");
		body.put("score", 75);
		body.putNull("reason");

		ObjectNode components = body.putObject("component_scores");

		if (target == TargetIndex.R1) {
			components.put("S_R", 60);
			components.put("S_W", 80);
			components.put("S_AI1", 90);
		} else {
			components.put("S_H", 70);
			components.put("S_AI2", 80);
		}

		ObjectNode quality = body.putObject("data_quality");

		quality.putArray("missing_features");
		quality.putNull("hold_reason");
		quality.put("work_expected_intervals", 54);
		quality.put("work_rain_valid_intervals", 54);
		quality.put("prior_rain_valid_intervals", 144);
		quality.put("work_wind_valid_intervals", 54);
		quality.put("work_temperature_valid_intervals", 54);
		quality.put("work_humidity_valid_intervals", 54);
		quality.put("work_heat_valid_intervals", 54);

		ObjectNode reference = body.putObject("model_reference");

		reference.put("algorithm", MODEL_VERSION);
		reference.put("model_manifest_sha256", "a".repeat(64));
		reference.put("weights_sha256", "b".repeat(64));
		reference.put("threshold_reference_version", "threshold-v1");
		reference.put("decision_policy_version", "decision-v1");

		return body;
	}

	private ReceivedWeatherAssessmentResult received(ObjectNode body) {
		WeatherAssessmentResult result = objectMapper.readerFor(WeatherAssessmentResult.class).readValue(body);

		String payload = json.encode(body);

		return new ReceivedWeatherAssessmentResult(result, body, payload, json.fingerprint(payload));
	}

	private void assertRejected(WeatherAssessmentJob job, ReceivedWeatherAssessmentResult received, String errorCode) {
		assertThatThrownBy(() -> validator.validate(job, received)).isInstanceOfSatisfying(
			WeatherAssessmentResultException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
	}

	private static ObjectNode child(ObjectNode parent, String field) {
		return (ObjectNode)parent.get(field);
	}

	private static Arguments change(String description, Consumer<ObjectNode> change) {
		return Arguments.of(description, change);
	}
}