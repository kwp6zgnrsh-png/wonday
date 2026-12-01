package com.wonday.insurance.platform;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

// 보험 수신 DTO FarmWorkResponse.Assignment의 작업형태 nullable 호환(검증자 작성, 2026-12-01).
// 농업 서버 응답·저장된 스냅숏 JSON을 역직렬화한 뒤 Bean Validation만 확인한다. 실제 농업 서버·DB는 쓰지 않는다.
class WorkGroupOnlyAssignmentTests {
	private ValidatorFactory validators;
	private final ObjectMapper json = JsonMapper.builder().findAndAddModules().build();

	@BeforeEach void open() { validators = Validation.buildDefaultValidatorFactory(); }
	@AfterEach void close() { validators.close(); }

	private ObjectNode body() {
		return (ObjectNode) json.readTree(json.writeValueAsString(WorkChangePollingTests.assignment(7001)));
	}
	private FarmWorkResponse.Assignment read(ObjectNode node) {
		return json.readValue(json.writeValueAsString(node), FarmWorkResponse.Assignment.class);
	}
	private boolean valid(ObjectNode node) { return validators.getValidator().validate(read(node)).isEmpty(); }

	@Test
	void newAgreementWithNullWorkTypeAndWorkGroupIsAcceptedAndKeptNull() {
		var node = body().put("agreedWorkGroupId", "OPEN_FIELD_HARVEST");
		node.putNull("agreedWorkTypeCode");
		assertThat(valid(node)).isTrue();
		assertThat(read(node).agreedWorkTypeCode()).isNull();
		node.remove("agreedWorkTypeCode");
		assertThat(valid(node)).as("필드 생략도 null과 같음").isTrue();
	}

	@Test
	void nullWorkTypeWithoutWorkGroupIsRejected() {
		var node = body();
		node.putNull("agreedWorkTypeCode"); node.putNull("agreedWorkGroupId");
		assertThat(valid(node)).isFalse();
		node.remove("agreedWorkGroupId");
		assertThat(valid(node)).isFalse();
	}

	@Test
	void legacyCodeKeepsOldRulesAndOriginalValue() {
		assertThat(valid(body())).as("기존 코드 + 작업군 없음(기존 약정)").isTrue();
		assertThat(read(body()).agreedWorkTypeCode()).isEqualTo("HARVEST");
		assertThat(valid(body().put("agreedWorkTypeCode", "W".repeat(40)))).isTrue();
		assertThat(valid(body().put("agreedWorkTypeCode", "W".repeat(41)))).isFalse();
		for (var blank : new String[] {"", " ", "\t"}) {
			assertThat(valid(body().put("agreedWorkTypeCode", blank))).as("[" + blank + "]").isFalse();
			assertThat(valid(body().put("agreedWorkTypeCode", blank).put("agreedWorkGroupId", "OPEN_FIELD_HARVEST")))
				.as("작업군이 있어도 빈 코드는 거절 [" + blank + "]").isFalse();
		}
	}

	@Test
	void compatibilityCheckIsNotSerialized() {
		var node = body().put("agreedWorkGroupId", "FACILITY_HARVEST");
		node.putNull("agreedWorkTypeCode");
		var out = json.readTree(json.writeValueAsString(read(node)));
		assertThat(out.has("workTypeCompatible")).isFalse();
		assertThat(out.get("agreedWorkTypeCode").isNull()).isTrue();
	}
}
