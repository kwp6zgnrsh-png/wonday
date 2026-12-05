package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/* kwp6zgnrsh */
@DisplayName("기상 계산 결과 메시지 Decoder 단위 테스트")
class WeatherAssessmentResultDecoderTest {

	private static final String REQUEST_ID = "abcdef01-2345-4678-9abc-0123456789ab";

	private WeatherAssessmentResultDecoder decoder;

	@BeforeEach
	void setUp() {
		ObjectMapper objectMapper = JsonMapper.builder().build();

		WeatherAssessmentJson json = new WeatherAssessmentJson(objectMapper);

		decoder = new WeatherAssessmentResultDecoder(objectMapper, json);
	}

	@Test
	@DisplayName("정상 계산 결과의 식별값과 점수 및 원본을 읽는다")
	void decodeCalculatedResult() {
		String payload = calculated("83.125");

		ReceivedWeatherAssessmentResult received = decoder.decode(message(payload));

		assertThat(received.result().requestId()).isEqualTo(REQUEST_ID);

		assertThat(received.result().claimCaseId()).isEqualTo(123L);

		assertThat(received.result().targetIndex()).isEqualTo(TargetIndex.R1);

		assertThat(received.result().status()).isEqualTo(ResultStatus.CALCULATED);

		assertThat(received.result().score()).isEqualByComparingTo("83.125");

		assertThat(received.result().reason()).isNull();
		assertThat(received.payload()).isEqualTo(payload);

		assertThat(received.body().get("request_id").asString()).isEqualTo(REQUEST_ID);

		assertThat(received.fingerprint()).matches("[0-9a-f]{64}");
	}

	@ParameterizedTest(name = "점수={0}")
	@ValueSource(strings = {"0", "100"})
	@DisplayName("계산 점수의 최솟값과 최댓값을 허용한다")
	void acceptScoreBoundaries(String score) {
		ReceivedWeatherAssessmentResult received = decoder.decode(message(calculated(score)));

		assertThat(received.result().score()).isEqualByComparingTo(score);
	}

	@ParameterizedTest(name = "상태={0}")
	@ValueSource(strings = {"PENDING", "REJECTED", "FAILED"})
	@DisplayName("미계산 결과는 null 점수와 사유 코드를 읽는다")
	void decodeNonCalculatedResult(String status) {
		String payload = body("123", "R2", status, "null", "\"INSUFFICIENT_WEATHER\"");

		ReceivedWeatherAssessmentResult received = decoder.decode(message(payload));

		assertThat(received.result().status()).isEqualTo(ResultStatus.valueOf(status));

		assertThat(received.result().targetIndex()).isEqualTo(TargetIndex.R2);

		assertThat(received.result().score()).isNull();

		assertThat(received.result().reason()).isEqualTo("INSUFFICIENT_WEATHER");
	}

	@ParameterizedTest(name = "잘못된 점수={0}")
	@ValueSource(strings = {"-0.001", "100.001", "\"50\"", "null", "true", "{}", "[]"})
	@DisplayName("계산 완료 결과의 점수 타입과 범위를 검사한다")
	void rejectInvalidCalculatedScore(String score) {
		assertInvalid(message(calculated(score)));
	}

	@ParameterizedTest(name = "잘못된 청구 ID={0}")
	@ValueSource(strings = {"0", "-1", "123.0", "\"123\"", "null", "true", "9223372036854775808"})
	@DisplayName("청구 ID는 양의 long 정수만 허용한다")
	void rejectInvalidClaimId(String claimId) {
		assertInvalid(message(body(claimId, "R1", "CALCULATED", "50", "null")));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidBodies")
	@DisplayName("잘못된 JSON 구조와 결과 필드를 거절한다")
	void rejectInvalidBody(String description, String payload) {
		assertInvalid(message(payload));
	}

	static Stream<Arguments> invalidBodies() {
		String normal = calculated("50");

		return Stream.of(Arguments.of("JSON 배열", "[]"), Arguments.of("JSON null", "null"),
			Arguments.of("잘못된 JSON 문법", "{"), Arguments.of("뒤에 추가된 JSON", normal + "{}"),
			Arguments.of("중복된 JSON 필드", normal.replace("\"score\": 50", "\"score\": 50, \"score\": 60")),
			Arguments.of("누락된 score", normal.replace("\"score\": 50,", "")),
			Arguments.of("누락된 reason", normal.replace("\"score\": 50,\n  \"reason\": null", "\"score\": 50")),
			Arguments.of("지원하지 않는 지수", body("123", "R3", "CALCULATED", "50", "null")),
			Arguments.of("지원하지 않는 상태", body("123", "R1", "SUCCESS", "50", "null")),
			Arguments.of("계산 완료 결과의 사유가 null이 아님", body("123", "R1", "CALCULATED", "50", "\"UNEXPECTED_REASON\"")),
			Arguments.of("미계산 결과에 숫자 점수가 있음", body("123", "R1", "PENDING", "50", "\"INSUFFICIENT_WEATHER\"")),
			Arguments.of("미계산 결과의 사유가 null", body("123", "R1", "FAILED", "null", "null")),
			Arguments.of("사유 코드에 소문자와 공백이 있음", body("123", "R1", "REJECTED", "null", "\"invalid reason\"")),
			Arguments.of("요청 ID가 UUID가 아님", normal.replace(REQUEST_ID, "invalid-request")),
			Arguments.of("요청 ID가 표준 소문자 UUID가 아님", normal.replace(REQUEST_ID, "ABCDEF01-2345-4678-9ABC-0123456789AB")));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidProperties")
	@DisplayName("AMQP 형식과 본문 식별값이 맞지 않으면 거절한다")
	void rejectInvalidProperties(String description, Consumer<MessageProperties> change) {
		Message message = message(calculated("50"));

		change.accept(message.getMessageProperties());

		assertInvalid(message);
	}

	static Stream<Arguments> invalidProperties() {
		return Stream.of(Arguments.of("지원하지 않는 Content-Type",
				(Consumer<MessageProperties>)properties -> properties.setContentType("text/plain")),
			Arguments.of("지원하지 않는 문자 인코딩",
				(Consumer<MessageProperties>)properties -> properties.setContentEncoding("UTF-16")),
			Arguments.of("잘못된 메시지 유형",
				(Consumer<MessageProperties>)properties -> properties.setType("weather.score.request.v1")),
			Arguments.of("잘못된 스키마 버전",
				(Consumer<MessageProperties>)properties -> properties.setHeader("schema_version", "weather-score.v2")),
			Arguments.of("누락된 스키마 버전",
				(Consumer<MessageProperties>)properties -> properties.getHeaders().remove("schema_version")),
			Arguments.of("다른 correlationId",
				(Consumer<MessageProperties>)properties -> properties.setCorrelationId("another-request")),
			Arguments.of("다른 messageId",
				(Consumer<MessageProperties>)properties -> properties.setMessageId("another-result")));
	}

	@Test
	@DisplayName("올바르지 않은 UTF-8 바이트를 거절한다")
	void rejectMalformedUtf8() {
		Message message = new Message(new byte[] {(byte)0xC3, (byte)0x28}, properties());

		assertInvalid(message);
	}

	@ParameterizedTest(name = "본문 크기={0}")
	@ValueSource(ints = {0, 262145})
	@DisplayName("비어 있거나 256KiB를 초과하는 본문을 거절한다")
	void rejectInvalidBodySize(int size) {
		assertInvalid(new Message(new byte[size], properties()));
	}

	@Test
	@DisplayName("동일한 숫자의 소수 표기가 달라도 결과 지문은 같다")
	void normalizeNumericRepresentationInFingerprint() {
		ReceivedWeatherAssessmentResult first = decoder.decode(message(calculated("12.500")));

		ReceivedWeatherAssessmentResult second = decoder.decode(message(calculated("12.5")));

		assertThat(first.fingerprint()).isEqualTo(second.fingerprint());
	}

	@Test
	@DisplayName("서로 다른 점수는 서로 다른 결과 지문을 갖는다")
	void distinguishDifferentScores() {
		ReceivedWeatherAssessmentResult first = decoder.decode(message(calculated("12.5")));

		ReceivedWeatherAssessmentResult second = decoder.decode(message(calculated("12.6")));

		assertThat(first.fingerprint()).isNotEqualTo(second.fingerprint());
	}

	private void assertInvalid(Message message) {
		assertThatThrownBy(() -> decoder.decode(message)).isInstanceOfSatisfying(WeatherAssessmentResultException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo("INVALID_ASSESSMENT_RESULT"));
	}

	private static Message message(String payload) {
		return new Message(payload.getBytes(StandardCharsets.UTF_8), properties());
	}

	private static MessageProperties properties() {
		MessageProperties properties = new MessageProperties();

		properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
		properties.setContentEncoding(StandardCharsets.UTF_8.name());
		properties.setType(WeatherAssessmentMessaging.RESULT_TYPE);
		properties.setHeader("schema_version", WeatherAssessmentMessaging.SCHEMA_VERSION);
		properties.setCorrelationId(REQUEST_ID);
		properties.setMessageId(REQUEST_ID + ":result:v1");

		return properties;
	}

	private static String calculated(String score) {
		return body("123", "R1", "CALCULATED", score, "null");
	}

	private static String body(String claimId, String target, String status, String score, String reason) {
		return """
			{
			  "request_id": "%s",
			  "claim_case_id": %s,
			  "target_index": "%s",
			  "status": "%s",
			  "score": %s,
			  "reason": %s
			}
			""".formatted(REQUEST_ID, claimId, target, status, score, reason);
	}
}