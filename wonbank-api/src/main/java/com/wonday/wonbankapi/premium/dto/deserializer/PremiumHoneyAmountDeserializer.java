package com.wonday.wonbankapi.premium.dto.deserializer;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;

import tools.jackson.databind.DeserializationContext;

/** 생략된 기존 요청만 현금 전액으로 처리한다. 명시적 null과 정수가 아닌 값은 거절한다. */
public class PremiumHoneyAmountDeserializer extends StrictLongDeserializer {

	@Override
	public Long getAbsentValue(DeserializationContext context) {
		return 0L;
	}
}
