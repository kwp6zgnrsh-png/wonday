package com.wonday.wonbankapi.premium.dto.deserializer;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class PremiumPaymentAttemptNumberDeserializer extends ValueDeserializer<Long> {

	@Override
	public Long deserialize(JsonParser parser, DeserializationContext context) {
		if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
			return context.reportInputMismatch(Long.class, "출금 시도 번호는 소수점 없는 JSON 정수여야 합니다.");
		}

		long value = parser.getLongValue();

		if (value <= 0) {
			return context.reportInputMismatch(Long.class, "출금 시도 번호는 양수여야 합니다.");
		}

		return value;
	}

	@Override
	public Long getAbsentValue(DeserializationContext context) {
		// 기존 호출자가 필드를 생략하면 최초 시도로 처리한다.
		return 1L;
	}

	@Override
	public Long getNullValue(DeserializationContext context) {
		return context.reportInputMismatch(Long.class, "출금 시도 번호는 null일 수 없습니다.");
	}
}