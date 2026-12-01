package com.wonday.insurance.work;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 농업 플랫폼과 모델이 합의한 작업군. 작물·작업 코드로 추론하거나 임의의 기본값을 적용하지 않는다. */
@JsonDeserialize(using = WorkGroupId.Deserializer.class)
public enum WorkGroupId {
	OPEN_FIELD_HARVEST,
	OPEN_FIELD_TRANSPLANTING,
	OPEN_FIELD_PESTICIDE_SPRAYING,
	FACILITY_HARVEST,
	FACILITY_TRANSPLANTING,
	FACILITY_PESTICIDE_SPRAYING;

	// enum 순번(숫자)·빈 문자열의 자동 변환을 막는다. JSON null과 필드 누락만 이전 약정으로 허용한다.
	public static final class Deserializer extends ValueDeserializer<WorkGroupId> {
		@Override
		public WorkGroupId deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_STRING)) {
				return (WorkGroupId) context.handleUnexpectedToken(WorkGroupId.class, parser);
			}
			String value = parser.getString();
			try {
				return WorkGroupId.valueOf(value);
			} catch (IllegalArgumentException invalid) {
				return (WorkGroupId) context.handleWeirdStringValue(WorkGroupId.class, value, "Unsupported work group");
			}
		}
	}
}
