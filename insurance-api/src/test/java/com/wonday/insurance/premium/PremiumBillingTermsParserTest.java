package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("보험료 상품 조건 JSON 파서 단위 테스트")
class PremiumBillingTermsParserTest {

	private static final String VALID = """
		{
		  "amount": 139000,
		  "currency": "KRW",
		  "billingPeriod": "ANNUAL",
		  "coveragePeriod": "P1Y",
		  "status": "PROJECT_CONFIRMED",
		  "installments": {
		    "count": 12,
		    "regularCount": 11,
		    "regularAmount": 11600,
		    "finalAmount": 11400,
		    "interval": "P1M"
		  }
		}
		""";

	private PremiumBillingTermsParser parser;

	@BeforeEach
	void setUp() {
		parser = new PremiumBillingTermsParser(new ObjectMapper());
	}

	@Test
	@DisplayName("확정 상품의 연 보험료와 분납 조건을 읽는다")
	void parsesConfirmedTerms() {
		PremiumBillingTerms result = parser.parse(VALID);

		assertThat(result).isEqualTo(new PremiumBillingTerms(139_000L, 12, 11, 11_600L, 11_400L));
	}

	@Test
	@DisplayName("판매 우선순위 등 추가 메타데이터가 있어도 보험료 조건을 읽는다")
	void allowsAdditionalMetadata() {
		String payload = VALID.replace("\"amount\": 139000", """
			"seedKey": "synthetic-product-v1",
			"salesPriorityVersion": 2,
			"amount": 139000
			""");

		assertThat(parser.parse(payload)).isEqualTo(parser.parse(VALID));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\n\t", "{", "null", "[]", "123", "\"text\"", "{}"})
	@DisplayName("없거나 잘못된 JSON은 청구 조건으로 사용하지 않는다")
	void rejectsInvalidJson(@Nullable String payload) {
		assertUnavailable(payload);
	}

	@ParameterizedTest
	@ValueSource(strings = {"amount", "currency", "billingPeriod", "coveragePeriod", "status", "installments", "count",
		"regularCount", "regularAmount", "finalAmount", "interval"})
	@DisplayName("필수 필드가 없으면 거절한다")
	void rejectsMissingField(String field) {
		// JSON 문법을 유지한 채 필드 이름을 바꿔 누락을 재현한다.
		String payload = VALID.replace("\"" + field + "\"", "\"unused_" + field + "\"");

		assertUnavailable(payload);
	}

	@ParameterizedTest
	@MethodSource("invalidNumbers")
	@DisplayName("금액과 회차는 범위 안의 양의 정수 JSON 토큰이어야 한다")
	void rejectsInvalidNumbers(String payload) {
		assertUnavailable(payload);
	}

	static Stream<Arguments> invalidNumbers() {
		return Stream.of(new String[] {"amount", "139000"}, new String[] {"count", "12"},
				new String[] {"regularCount", "11"}, new String[] {"regularAmount", "11600"},
				new String[] {"finalAmount", "11400"})
			.flatMap(
				field -> Stream.of("null", "\"100\"", "1.5", "10000.0", "1e4", "0", "-1", "true", "9223372036854775808")
					.map(token -> Arguments.of(replaceToken(field[0], field[1], token))));
	}

	@ParameterizedTest
	@MethodSource("unsupportedTerms")
	@DisplayName("지원하지 않는 통화·주기·기간·상품 상태는 거절한다")
	void rejectsUnsupportedTerms(String payload) {
		assertUnavailable(payload);
	}

	static Stream<Arguments> unsupportedTerms() {
		return Stream.of(Arguments.of(replaceToken("currency", "\"KRW\"", "\"USD\"")),
			Arguments.of(replaceToken("currency", "\"KRW\"", "null")),
			Arguments.of(replaceToken("billingPeriod", "\"ANNUAL\"", "\"MONTHLY\"")),
			Arguments.of(replaceToken("coveragePeriod", "\"P1Y\"", "\"P6M\"")),
			Arguments.of(replaceToken("status", "\"PROJECT_CONFIRMED\"", "\"PENDING_PRICING\"")),
			Arguments.of(replaceToken("interval", "\"P1M\"", "\"P1Y\"")));
	}

	@ParameterizedTest
	@MethodSource("inconsistentTerms")
	@DisplayName("회차 구성과 분납 합계가 잘못되면 거절한다")
	void rejectsInconsistentTerms(String payload) {
		assertUnavailable(payload);
	}

	static Stream<Arguments> inconsistentTerms() {
		return Stream.of(Arguments.of(replaceToken("amount", "139000", "139001")),
			Arguments.of(replaceToken("count", "12", "11")), Arguments.of(replaceToken("regularCount", "11", "10")),
			Arguments.of(replaceToken("regularAmount", "11600", "11601")),
			Arguments.of(replaceToken("finalAmount", "11400", "11401")),
			Arguments.of(replaceToken("count", "12", "2147483648")));
	}

	@Test
	@DisplayName("분납 합계가 long 범위를 초과하면 거절한다")
	void rejectsTotalOverflow() {
		String payload = replaceToken("regularAmount", "11600", "9223372036854775807");

		assertUnavailable(payload);
	}

	@Test
	@DisplayName("최상위 필드의 중복을 거절한다")
	void rejectsDuplicateRootField() {
		String payload = VALID.replace("\"amount\": 139000", "\"amount\": 139000, \"amount\": 139000");

		assertUnavailable(payload);
	}

	@Test
	@DisplayName("분납 조건 내부의 중복 필드를 거절한다")
	void rejectsDuplicateInstallmentField() {
		String payload = VALID.replace("\"count\": 12", "\"count\": 12, \"count\": 12");

		assertUnavailable(payload);
	}

	@Test
	@DisplayName("정상 JSON 뒤에 추가 JSON이 붙으면 거절한다")
	void rejectsTrailingJson() {
		assertUnavailable(VALID + "{}");
	}

	private static String replaceToken(String field, String originalToken, String replacementToken) {
		String original = "\"" + field + "\": " + originalToken;

		// 필드명이 바뀌어 치환이 무효가 되면 테스트 준비 단계에서 실패한다.
		assertThat(VALID).contains(original);

		return VALID.replace(original, "\"" + field + "\": " + replacementToken);
	}

	private void assertUnavailable(@Nullable String payload) {
		assertThatThrownBy(() -> parser.parse(payload)).isInstanceOfSatisfying(PremiumBillingException.class,
			exception -> {
				assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
				assertThat(exception.getCode()).isEqualTo("PREMIUM_BILLING_TERMS_UNAVAILABLE");
				assertThat(exception.getMessage()).isEqualTo("계약의 보험료 조건을 확인할 수 없습니다.");
				assertThat(exception.getCause()).isNull();
			});
	}
}