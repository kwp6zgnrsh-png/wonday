package com.wonday.wonbankapi.funding.dto;

import static org.assertj.core.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("모의 자금 공급 요청 DTO 역직렬화 테스트")
class SimulationFundingRequestTest {

	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";

	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private final ObjectMapper objectMapper = JsonMapper.builder().build();

	@Test
	@DisplayName("공급 참조값·대상 계좌·금액을 요청 객체로 읽는다")
	void readsValidRequest() {
		SimulationFundingRequest request = read(validFields());

		assertThat(request.fundingRef()).isEqualTo(FUNDING_REF);
		assertThat(request.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(request.amount()).isEqualTo(10_000L);
	}

	@Test
	@DisplayName("공급 참조값과 대상 계좌 UUID를 소문자로 정규화한다")
	void normalizesUuidReferences() {
		Map<String, Object> fields = validFields();

		fields.put("fundingRef", "BBBBBBBB-CCCC-4DDD-8EEE-FFFFFFFFFFFF");
		fields.put("accountRef", "AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE");

		SimulationFundingRequest request = read(fields);

		assertThat(request.fundingRef()).isEqualTo("bbbbbbbb-cccc-4ddd-8eee-ffffffffffff");

		assertThat(request.accountRef()).isEqualTo(ACCOUNT_REF);
	}

	@ParameterizedTest
	@ValueSource(longs = {1L, Long.MAX_VALUE})
	@DisplayName("양수인 long 경계값을 정밀도 손실 없이 읽는다")
	void readsPositiveLongBoundaries(long amount) {
		Map<String, Object> fields = validFields();
		fields.put("amount", amount);

		SimulationFundingRequest request = read(fields);

		assertThat(request.amount()).isEqualTo(amount);
	}

	@ParameterizedTest
	@ValueSource(strings = {"fundingRef", "accountRef", "amount"})
	@DisplayName("필수 필드가 누락되면 요청 객체를 생성하지 않는다")
	void rejectsMissingFields(String field) {
		Map<String, Object> fields = validFields();
		fields.remove(field);

		assertThatThrownBy(() -> read(fields)).isInstanceOf(JacksonException.class);
	}

	@ParameterizedTest
	@MethodSource("invalidFields")
	@DisplayName("잘못된 UUID와 유효하지 않은 금액을 거절한다")
	void rejectsInvalidFields(String field, Object value) {
		Map<String, Object> fields = validFields();
		fields.put(field, value);

		assertThatThrownBy(() -> read(fields)).isInstanceOf(JacksonException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"10000.75", "10000.0", "1e4", "\"10000\"", "true", "[]", "{}", "9223372036854775808",
		"-9223372036854775809"})
	@DisplayName("정수 토큰이 아니거나 long 범위를 벗어난 금액을 거절한다")
	void rejectsNonIntegerOrOverflowAmount(String amountToken) {
		String json = """
			{
			  "fundingRef": "%s",
			  "accountRef": "%s",
			  "amount": %s
			}
			""".formatted(FUNDING_REF, ACCOUNT_REF, amountToken);

		assertThatThrownBy(() -> objectMapper.readValue(json, SimulationFundingRequest.class)).isInstanceOf(
			JacksonException.class);
	}

	private SimulationFundingRequest read(Map<String, Object> fields) {
		String json = objectMapper.writeValueAsString(fields);

		return objectMapper.readValue(json, SimulationFundingRequest.class);
	}

	private Map<String, Object> validFields() {
		Map<String, Object> fields = new LinkedHashMap<>();

		fields.put("fundingRef", FUNDING_REF);
		fields.put("accountRef", ACCOUNT_REF);
		fields.put("amount", 10_000L);

		return fields;
	}

	private static Stream<Arguments> invalidFields() {
		return Stream.of(Arguments.of("fundingRef", null), Arguments.of("fundingRef", ""),
			Arguments.of("fundingRef", " "), Arguments.of("fundingRef", "invalid"),
			Arguments.of("fundingRef", "1-1-1-1-1"), Arguments.of("fundingRef", " " + FUNDING_REF),
			Arguments.of("fundingRef", FUNDING_REF + " "),

			Arguments.of("accountRef", null), Arguments.of("accountRef", ""), Arguments.of("accountRef", " "),
			Arguments.of("accountRef", "invalid"), Arguments.of("accountRef", "1-1-1-1-1"),
			Arguments.of("accountRef", " " + ACCOUNT_REF), Arguments.of("accountRef", ACCOUNT_REF + " "),

			Arguments.of("amount", null), Arguments.of("amount", 0L), Arguments.of("amount", -1L),
			Arguments.of("amount", Long.MIN_VALUE));
	}
}