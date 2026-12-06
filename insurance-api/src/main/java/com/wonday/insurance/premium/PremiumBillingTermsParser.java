package com.wonday.insurance.premium;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
class PremiumBillingTermsParser {

	private final ObjectReader reader;

	PremiumBillingTermsParser(ObjectMapper objectMapper) {
		this.reader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	PremiumBillingTerms parse(String payload) {
		if (payload == null || payload.isBlank()) {
			throw unavailable();
		}

		try {
			JsonNode root = reader.readTree(payload);

			if (root == null || !root.isObject()) {
				throw unavailable();
			}

			requireText(root, "currency", "KRW");
			requireText(root, "billingPeriod", "ANNUAL");
			requireText(root, "coveragePeriod", "P1Y");
			requireText(root, "status", "PROJECT_CONFIRMED");

			JsonNode installments = root.get("installments");

			if (installments == null || !installments.isObject()) {
				throw unavailable();
			}

			requireText(installments, "interval", "P1M");

			return new PremiumBillingTerms(positiveLong(root, "amount"), positiveInt(installments, "count"),
				positiveInt(installments, "regularCount"), positiveLong(installments, "regularAmount"),
				positiveLong(installments, "finalAmount"));
		} catch (JacksonException | IllegalArgumentException exception) {
			// 상품 JSON과 원본 파싱 예외를 응답에 노출하지 않는다.
			throw unavailable();
		}
	}

	private void requireText(JsonNode object, String field, String expected) {
		JsonNode value = object.get(field);

		if (value == null || !value.isString() || !expected.equals(value.asString())) {
			throw unavailable();
		}
	}

	private long positiveLong(JsonNode object, String field) {
		JsonNode value = object.get(field);

		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
			throw unavailable();
		}

		return value.longValue();
	}

	private int positiveInt(JsonNode object, String field) {
		long value = positiveLong(object, field);

		if (value > Integer.MAX_VALUE) {
			throw unavailable();
		}

		return (int)value;
	}

	private PremiumBillingException unavailable() {
		return new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_BILLING_TERMS_UNAVAILABLE",
			"계약의 보험료 조건을 확인할 수 없습니다.");
	}
}