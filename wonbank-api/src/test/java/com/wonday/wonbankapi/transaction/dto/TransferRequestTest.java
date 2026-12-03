package com.wonday.wonbankapi.transfer.dto;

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

@DisplayName("일반 이체 요청 DTO 역직렬화 테스트")
class TransferRequestTest {

	private static final String TRANSFER_REF = "33333333-4444-4555-8666-777777777777";

	private static final String SOURCE_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String DESTINATION_NUMBER = "1002123456789";

	private final ObjectMapper objectMapper = JsonMapper.builder().build();

	@ParameterizedTest
	@ValueSource(longs = {1L, Long.MAX_VALUE})
	@DisplayName("양수인 long 경계값을 정밀도 손실 없이 읽는다")
	void readsPositiveLongBoundaries(long amount) {
		Map<String, Object> fields = validFields();
		fields.put("amount", amount);

		TransferRequest request = read(fields);

		assertThat(request.amount()).isEqualTo(amount);
	}

	@Test
	@DisplayName("UUID 대소문자와 계좌번호 하이픈을 표준 형식으로 정규화한다")
	void normalizesEquivalentInputs() {
		Map<String, Object> fields = validFields();

		fields.put("sourceAccountRef", "AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE");
		fields.put("destinationAccountNumber", "1002-123-456789");

		TransferRequest request = read(fields);

		assertThat(request.transferRef()).isEqualTo(TRANSFER_REF);
		assertThat(request.sourceAccountRef()).isEqualTo(SOURCE_REF);
		assertThat(request.destinationBankCode()).isEqualTo("020");
		assertThat(request.destinationAccountNumber()).isEqualTo(DESTINATION_NUMBER);
	}

	@ParameterizedTest
	@MethodSource("invalidFields")
	@DisplayName("유효하지 않은 필드 값은 요청 객체로 생성하지 않는다")
	void rejectsInvalidFields(String field, Object value) {
		Map<String, Object> fields = validFields();
		fields.put(field, value);

		assertThatThrownBy(() -> read(fields)).isInstanceOf(JacksonException.class);
	}

	static Stream<Arguments> invalidFields() {
		return Stream.of(Arguments.of("transferRef", null), Arguments.of("transferRef", ""),
			Arguments.of("transferRef", "1-1-1-1-1"),

			Arguments.of("sourceAccountRef", null), Arguments.of("sourceAccountRef", "invalid"),

			Arguments.of("destinationBankCode", null), Arguments.of("destinationBankCode", "20"),
			Arguments.of("destinationBankCode", "0020"), Arguments.of("destinationBankCode", "ABC"),

			Arguments.of("destinationAccountNumber", null), Arguments.of("destinationAccountNumber", ""),
			Arguments.of("destinationAccountNumber", "100212345678"),
			Arguments.of("destinationAccountNumber", "10021234567890"),
			Arguments.of("destinationAccountNumber", "1002123-456789"),
			Arguments.of("destinationAccountNumber", "1002-123-45678X"),
			Arguments.of("destinationAccountNumber", " 1002123456789 "),

			Arguments.of("amount", null), Arguments.of("amount", 0L), Arguments.of("amount", Long.MIN_VALUE));
	}

	@ParameterizedTest
	@ValueSource(strings = {"transferRef", "sourceAccountRef", "destinationBankCode", "destinationAccountNumber",
		"amount"})
	@DisplayName("필수 필드가 누락되면 요청 객체를 생성하지 않는다")
	void rejectsMissingFields(String field) {
		Map<String, Object> fields = validFields();
		fields.remove(field);

		assertThatThrownBy(() -> read(fields)).isInstanceOf(JacksonException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"1000.75", "1000.0", "1e3", "\"1000\"", "true", "[]", "{}", "9223372036854775808"})
	@DisplayName("정수 토큰이 아니거나 long 범위를 초과한 금액을 거절한다")
	void rejectsNonIntegerOrOverflowAmount(String amountToken) {
		String json = """
			{
			  "transferRef": "%s",
			  "sourceAccountRef": "%s",
			  "destinationBankCode": "020",
			  "destinationAccountNumber": "%s",
			  "amount": %s
			}
			""".formatted(TRANSFER_REF, SOURCE_REF, DESTINATION_NUMBER, amountToken);

		assertThatThrownBy(() -> objectMapper.readValue(json, TransferRequest.class)).isInstanceOf(
			JacksonException.class);
	}

	@Test
	@DisplayName("요청 객체 문자열에 계좌번호와 요청 참조값을 노출하지 않는다")
	void toStringDoesNotExposeRequestDetails() {
		TransferRequest request = read(validFields());

		assertThat(request.toString()).doesNotContain(DESTINATION_NUMBER, SOURCE_REF, TRANSFER_REF);
	}

	private TransferRequest read(Map<String, Object> fields) {
		String json = objectMapper.writeValueAsString(fields);

		return objectMapper.readValue(json, TransferRequest.class);
	}

	private Map<String, Object> validFields() {
		Map<String, Object> fields = new LinkedHashMap<>();

		fields.put("transferRef", TRANSFER_REF);
		fields.put("sourceAccountRef", SOURCE_REF);
		fields.put("destinationBankCode", "020");
		fields.put("destinationAccountNumber", DESTINATION_NUMBER);
		fields.put("amount", 1_000L);

		return fields;
	}
}