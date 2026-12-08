package com.wonday.wonbankapi.premium.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("보험료 출금 요청의 시도 번호 입력 검증 단위 테스트")
class PremiumPaymentRequestTest {

	private static final String GRANT_REF = "abcdefab-1234-4abc-8def-abcdefabcdef";

	private final ObjectMapper objectMapper = JsonMapper.builder().build();

	@Test
	@DisplayName("기존 JSON 요청에서 시도 번호를 생략하면 1번으로 처리한다")
	void defaultsMissingAttemptNumberToOne() {
		PremiumPaymentRequest request = read(json(""));

		assertThat(request.attemptNumber()).isEqualTo(1L);
		assertThat(request.contractId()).isEqualTo(42L);
		assertThat(request.installmentNumber()).isEqualTo(1L);
		assertThat(request.externalMemberId()).isEqualTo("7");
		assertThat(request.grantRef()).isEqualTo(GRANT_REF);
		assertThat(request.amount()).isEqualTo(11_600L);
	}

	@ParameterizedTest
	@ValueSource(longs = {1L, 2L, Long.MAX_VALUE})
	@DisplayName("양의 정수 시도 번호를 그대로 받는다")
	void acceptsPositiveAttemptNumber(long attemptNumber) {
		PremiumPaymentRequest request = read(json(", \"attemptNumber\": " + attemptNumber));

		assertThat(request.attemptNumber()).isEqualTo(attemptNumber);
	}

	@ParameterizedTest
	@ValueSource(strings = {"null", "0", "-1", "1.0", "1.75", "1e0", "\"1\"", "\"\"", "true", "[]", "{}",
		"9223372036854775808", "-9223372036854775809"})
	@DisplayName("명시적인 null과 잘못된 형식 및 범위의 시도 번호는 거절한다")
	void rejectsInvalidAttemptNumber(String token) {
		String payload = json(", \"attemptNumber\": " + token);

		assertThatThrownBy(() -> read(payload)).isInstanceOf(JacksonException.class);
	}

	@Test
	@DisplayName("기존 5개 인자 생성자는 최초 시도인 1번으로 생성한다")
	void preservesExistingConstructor() {
		PremiumPaymentRequest request = new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L);

		assertThat(request.attemptNumber()).isEqualTo(1L);
	}

	@Test
	@DisplayName("새 생성자는 지정한 시도 번호를 사용한다")
	void acceptsExplicitAttemptNumberInConstructor() {
		PremiumPaymentRequest request = new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L, 2L);

		assertThat(request.attemptNumber()).isEqualTo(2L);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L})
	@DisplayName("Java 생성자도 0 이하의 시도 번호를 거절한다")
	void constructorRejectsNonPositiveAttemptNumber(long attemptNumber) {
		assertThatThrownBy(
			() -> new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L, attemptNumber)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("시도 번호가 달라도 회차의 업무 키는 유지한다")
	void preservesBusinessReferenceAcrossAttempts() {
		PremiumPaymentRequest first = new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L, 1L);

		PremiumPaymentRequest second = new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L, 2L);

		assertThat(first.businessReference()).isEqualTo("premium:42:1");
		assertThat(second.businessReference()).isEqualTo(first.businessReference());
	}

	@Test
	@DisplayName("JSON 직렬화와 역직렬화 후에도 시도 번호를 유지한다")
	void preservesAttemptNumberAcrossJsonRoundTrip() {
		PremiumPaymentRequest original = new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L, 2L);

		String payload = objectMapper.writeValueAsString(original);
		PremiumPaymentRequest restored = read(payload);

		assertThat(restored).isEqualTo(original);
		assertThat(objectMapper.readTree(payload).get("attemptNumber").asLong()).isEqualTo(2L);
	}

	@Test
	@DisplayName("새 시도 번호를 추가해도 동의 UUID 정규화를 유지한다")
	void normalizesGrantRef() {
		PremiumPaymentRequest request = new PremiumPaymentRequest(42L, 1L, "7", "ABCDEFAB-1234-4ABC-8DEF-ABCDEFABCDEF",
			11_600L, 2L);

		assertThat(request.grantRef()).isEqualTo(GRANT_REF);
		assertThat(request.attemptNumber()).isEqualTo(2L);
	}

	@Test
	@DisplayName("꿀머니 생략은 현금 전액이며 기존 생성자도 동일하다")
	void defaultsMissingHoneyToCashOnly() {
		PremiumPaymentRequest request = read(json(""));
		assertThat(request.honeyAmount()).isZero();
		assertThat(request.cashAmount()).isEqualTo(11_600L);
		assertThat(new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L).honeyAmount()).isZero();
		assertThat(new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L, 2L).honeyAmount()).isZero();
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, 1L, 3_000L, 11_600L})
	@DisplayName("현금 전액·혼합·꿀머니 전액의 금액을 보존한다")
	void preservesHoneyAndCashSplit(long honeyAmount) {
		PremiumPaymentRequest request = read(json(", \"honeyAmount\": " + honeyAmount));
		assertThat(request.honeyAmount()).isEqualTo(honeyAmount);
		assertThat(request.cashAmount()).isEqualTo(11_600L - honeyAmount);
		assertThat(read(objectMapper.writeValueAsString(request))).isEqualTo(request);
	}

	@ParameterizedTest
	@ValueSource(strings = {"null", "-1", "11601", "1.0", "1e0", "\"1\"", "true", "[]", "{}",
		"9223372036854775808"})
	@DisplayName("잘못된 꿀머니 형식과 보험료 초과 사용은 거절한다")
	void rejectsInvalidHoney(String token) {
		assertThatThrownBy(() -> read(json(", \"honeyAmount\": " + token))).isInstanceOf(JacksonException.class);
	}

	@ParameterizedTest
	@ValueSource(longs = {-1L, 11_601L, Long.MAX_VALUE})
	@DisplayName("Java 요청에서도 음수와 보험료 초과 꿀머니를 거절한다")
	void constructorRejectsInvalidHoney(long honeyAmount) {
		assertThatThrownBy(() -> new PremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L, 1L, honeyAmount))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private PremiumPaymentRequest read(String payload) {
		return objectMapper.readValue(payload, PremiumPaymentRequest.class);
	}

	private String json(String attemptField) {
		return """
			{
			  "contractId": 42,
			  "installmentNumber": 1,
			  "externalMemberId": "7",
			  "grantRef": "%s",
			  "amount": 11600
			  %s
			}
			""".formatted(GRANT_REF, attemptField);
	}
}