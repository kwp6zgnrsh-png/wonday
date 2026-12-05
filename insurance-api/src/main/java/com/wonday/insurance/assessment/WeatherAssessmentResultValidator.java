package com.wonday.insurance.assessment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

import tools.jackson.databind.JsonNode;

/* kwp6zgnrsh */
@Component
class WeatherAssessmentResultValidator {

	private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);

	void validate(WeatherAssessmentJob job, ReceivedWeatherAssessmentResult received) {
		WeatherAssessmentResult result = received.result();

		validateRequest(job, result);

		if (result.status() == ResultStatus.CALCULATED || result.status() == ResultStatus.PENDING) {

			validateModelReference(job, received.body());
			validateComponentScores(job, received.body());
			validateDataQuality(received.body());
		}
	}

	private void validateRequest(WeatherAssessmentJob job, WeatherAssessmentResult result) {
		if (job.getRequestId() == null || !Objects.equals(job.getRequestId(), result.requestId())) {

			throw mismatch("저장된 요청 ID와 결과 요청 ID가 다릅니다.");
		}

		Long claimCaseId = result.claimCaseId();

		if (claimCaseId == null || job.getClaimCaseId() != claimCaseId.longValue()) {

			throw mismatch("저장된 청구 ID와 결과 청구 ID가 다릅니다.");
		}

		if (job.getTargetIndex() == null || job.getTargetIndex() != result.targetIndex()) {

			throw mismatch("저장된 계산 대상 지수와 결과 지수가 다릅니다.");
		}

		if (result.status() == null) {
			throw invalid("계산 결과 상태가 필요합니다.");
		}
	}

	private void validateModelReference(WeatherAssessmentJob job, JsonNode body) {
		JsonNode reference = requiredObject(body, "model_reference");

		String algorithm = requiredText(reference, "algorithm", 64);

		if (!job.getModelVersion().equals(algorithm)) {
			throw new WeatherAssessmentResultException("ASSESSMENT_MODEL_MISMATCH", "요청 당시 모델 버전과 결과의 알고리즘 버전이 다릅니다.");
		}

		validateSha256(reference, "model_manifest_sha256");
		validateSha256(reference, "weights_sha256");

		requiredText(reference, "threshold_reference_version", 64);
		requiredText(reference, "decision_policy_version", 64);
	}

	private void validateComponentScores(WeatherAssessmentJob job, JsonNode body) {
		JsonNode components = requiredObject(body, "component_scores");

		List<String> expectedFields =
			job.getTargetIndex() == TargetIndex.R1 ? List.of("S_R", "S_W", "S_AI1") : List.of("S_H", "S_AI2");

		for (String field : expectedFields) {
			JsonNode value = components.get(field);

			if (value == null) {
				throw invalid("계산 대상의 구성 점수 필드가 누락됐습니다.");
			}

			// 관측 부족 등으로 계산하지 못한 구성 점수는 null일 수 있다.
			if (value.isNull()) {
				continue;
			}

			if (!value.isNumber()) {
				throw invalid("구성 점수는 숫자 또는 null이어야 합니다.");
			}

			BigDecimal score = value.decimalValue();

			if (score.compareTo(BigDecimal.ZERO) < 0 || score.compareTo(MAX_SCORE) > 0) {

				throw invalid("구성 점수는 0~100이어야 합니다.");
			}
		}
	}

	private void validateDataQuality(JsonNode body) {
		JsonNode quality = requiredObject(body, "data_quality");

		JsonNode missingFeatures = quality.get("missing_features");

		if (missingFeatures == null || !missingFeatures.isArray()) {
			throw invalid("누락된 특성 목록은 JSON 배열이어야 합니다.");
		}

		for (JsonNode feature : missingFeatures) {
			if (!feature.isString() || feature.asString().isBlank()) {
				throw invalid("누락된 특성 이름은 비어 있지 않은 문자열이어야 합니다.");
			}
		}

		JsonNode holdReason = quality.get("hold_reason");

		if (holdReason == null) {
			throw invalid("계산 보류 사유 필드가 필요합니다.");
		}

		if (!holdReason.isNull() && (!holdReason.isString() || holdReason.asString().isBlank())) {

			throw invalid("계산 보류 사유는 문자열 또는 null이어야 합니다.");
		}

		int expectedIntervals = requiredCount(quality, "work_expected_intervals", 54);

		if (expectedIntervals != 54) {
			throw invalid("현재 지원하는 근로 구간은 54개 관측 구간입니다.");
		}

		requiredCount(quality, "work_rain_valid_intervals", 54);
		requiredCount(quality, "prior_rain_valid_intervals", 144);
		requiredCount(quality, "work_wind_valid_intervals", 54);
		requiredCount(quality, "work_temperature_valid_intervals", 54);
		requiredCount(quality, "work_humidity_valid_intervals", 54);
		requiredCount(quality, "work_heat_valid_intervals", 54);
	}

	private JsonNode requiredObject(JsonNode parent, String field) {
		JsonNode value = parent.get(field);

		if (value == null || !value.isObject()) {
			throw invalid("결과의 " + field + " 필드는 JSON 객체여야 합니다.");
		}

		return value;
	}

	private String requiredText(JsonNode parent, String field, int maxLength) {
		JsonNode value = parent.get(field);

		if (value == null || !value.isString()) {
			throw invalid("결과의 " + field + " 필드는 문자열이어야 합니다.");
		}

		String text = value.asString();

		if (text.isBlank() || text.length() > maxLength) {
			throw invalid("결과의 " + field + " 문자열 길이가 올바르지 않습니다.");
		}

		return text;
	}

	private void validateSha256(JsonNode parent, String field) {
		String value = requiredText(parent, field, 64);

		if (!value.matches("[0-9a-f]{64}")) {
			throw invalid("모델 참조 해시는 소문자 16진수 64자리여야 합니다.");
		}
	}

	private int requiredCount(JsonNode parent, String field, int maximum) {
		JsonNode value = parent.get(field);

		if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {

			throw invalid("관측 구간 수는 정수여야 합니다.");
		}

		int count = value.intValue();

		if (count < 0 || count > maximum) {
			throw invalid("관측 구간 수가 허용 범위를 벗어났습니다.");
		}

		return count;
	}

	private WeatherAssessmentResultException mismatch(String message) {
		return new WeatherAssessmentResultException("ASSESSMENT_RESULT_MISMATCH", message);
	}

	private WeatherAssessmentResultException invalid(String message) {
		return new WeatherAssessmentResultException("INVALID_ASSESSMENT_RESULT", message);
	}
}