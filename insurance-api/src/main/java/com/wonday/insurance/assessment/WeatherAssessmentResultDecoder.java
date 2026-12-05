package com.wonday.insurance.assessment;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.stereotype.Component;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
class WeatherAssessmentResultDecoder {

	private static final int MAX_BODY_BYTES = 256 * 1024;

	private final ObjectReader treeReader;
	private final ObjectReader resultReader;
	private final WeatherAssessmentJson json;

	WeatherAssessmentResultDecoder(ObjectMapper objectMapper, WeatherAssessmentJson json) {
		this.treeReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
			.with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

		this.resultReader = objectMapper.readerFor(WeatherAssessmentResult.class);

		this.json = json;
	}

	ReceivedWeatherAssessmentResult decode(Message message) {
		MessageProperties properties = message.getMessageProperties();

		validateProperties(properties);

		byte[] bytes = message.getBody();

		if (bytes.length == 0 || bytes.length > MAX_BODY_BYTES) {
			throw invalid("결과 메시지 크기가 허용 범위를 벗어났습니다.");
		}

		try {
			String payload = StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(bytes))
				.toString();

			JsonNode body = treeReader.readTree(payload);

			if (body == null || !body.isObject()) {
				throw invalid("결과 본문은 JSON 객체여야 합니다.");
			}

			String requestId = requiredText(body, "request_id");
			validateRequestId(requestId);

			if (!requestId.equals(properties.getCorrelationId()) || !(requestId + ":result:v1").equals(
				properties.getMessageId())) {
				throw invalid("본문과 AMQP 메시지의 요청 식별값이 일치하지 않습니다.");
			}

			validateClaimId(body);
			validateTargetIndex(body);
			validateStatusAndScore(body);

			WeatherAssessmentResult result = resultReader.readValue(body);

			return new ReceivedWeatherAssessmentResult(result, body, payload, json.fingerprint(payload));
		} catch (CharacterCodingException exception) {
			throw new WeatherAssessmentResultException("INVALID_ASSESSMENT_RESULT", "결과 메시지가 올바른 UTF-8 형식이 아닙니다.",
				exception);
		} catch (JacksonException exception) {
			throw new WeatherAssessmentResultException("INVALID_ASSESSMENT_RESULT", "결과 JSON을 해석할 수 없습니다.", exception);
		}
	}

	private void validateProperties(MessageProperties properties) {
		if (!MessageProperties.CONTENT_TYPE_JSON.equalsIgnoreCase(properties.getContentType())
			|| !StandardCharsets.UTF_8.name().equalsIgnoreCase(properties.getContentEncoding())
			|| !WeatherAssessmentMessaging.RESULT_TYPE.equals(properties.getType())
			|| !WeatherAssessmentMessaging.SCHEMA_VERSION.equals(properties.getHeaders().get("schema_version"))) {
			throw invalid("결과 메시지의 콘텐츠 형식·유형·스키마 버전이 올바르지 않습니다.");
		}
	}

	private void validateRequestId(String requestId) {
		try {
			String normalized = UUID.fromString(requestId).toString();

			if (!normalized.equals(requestId)) {
				throw invalid("결과 요청 ID는 저장된 표준 소문자 UUID 형식이어야 합니다.");
			}
		} catch (IllegalArgumentException exception) {
			throw invalid("결과 요청 ID가 UUID 형식이 아닙니다.");
		}
	}

	private void validateClaimId(JsonNode body) {
		JsonNode claimId = body.get("claim_case_id");

		if (claimId == null || !claimId.isIntegralNumber() || !claimId.canConvertToLong() || claimId.longValue() <= 0) {
			throw invalid("결과 청구 ID는 양의 long 정수여야 합니다.");
		}
	}

	private void validateTargetIndex(JsonNode body) {
		String value = requiredText(body, "target_index");

		try {
			TargetIndex.valueOf(value);
		} catch (IllegalArgumentException exception) {
			throw invalid("지원하지 않는 결과 지수입니다.");
		}
	}

	private void validateStatusAndScore(JsonNode body) {
		ResultStatus status;

		try {
			status = ResultStatus.valueOf(requiredText(body, "status"));
		} catch (IllegalArgumentException exception) {
			throw invalid("지원하지 않는 계산 결과 상태입니다.");
		}

		JsonNode score = body.get("score");
		JsonNode reason = body.get("reason");

		if (score == null || reason == null) {
			throw invalid("결과의 score와 reason 필드가 필요합니다.");
		}

		if (status == ResultStatus.CALCULATED) {
			if (!score.isNumber() || !reason.isNull()) {
				throw invalid("계산 완료 결과에는 숫자 점수와 null 사유가 필요합니다.");
			}

			BigDecimal value = score.decimalValue();

			if (value.compareTo(BigDecimal.ZERO) < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0) {
				throw invalid("계산 점수는 0~100이어야 합니다.");
			}

			return;
		}

		if (!score.isNull() || !reason.isString() || !reason.asString().matches("[A-Z][A-Z0-9_]{0,63}")) {
			throw invalid("미계산 결과에는 null 점수와 유효한 사유 코드가 필요합니다.");
		}
	}

	private String requiredText(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isString() || value.asString().isBlank()) {
			throw invalid("결과의 필수 문자열 필드가 올바르지 않습니다.");
		}

		return value.asString();
	}

	private WeatherAssessmentResultException invalid(String message) {
		return new WeatherAssessmentResultException("INVALID_ASSESSMENT_RESULT", message);
	}
}