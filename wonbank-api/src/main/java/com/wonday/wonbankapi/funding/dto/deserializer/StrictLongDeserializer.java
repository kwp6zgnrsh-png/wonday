package com.wonday.wonbankapi.funding.dto.deserializer;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class StrictLongDeserializer extends ValueDeserializer<Long> {

	@Override
	public Long deserialize(JsonParser parser, DeserializationContext context) {
		if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
			return context.reportInputMismatch(Long.class, "금액은 소수점 없는 JSON 정수여야 합니다.");
		}

		// long 범위를 벗어나면 Jackson 예외가 발생한다.
		return parser.getLongValue();
	}

	@Override
	public Long getNullValue(DeserializationContext context) {
		return context.reportInputMismatch(Long.class, "금액은 null일 수 없습니다.");
	}
}