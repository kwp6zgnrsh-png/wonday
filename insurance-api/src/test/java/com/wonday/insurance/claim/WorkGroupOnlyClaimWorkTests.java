package com.wonday.insurance.claim;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import com.wonday.insurance.work.WorkGroupId;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// 관리자 청구 상세 AdminClaimView.Work의 작업형태 nullable 호환(검증자 작성, 2026-12-01).
// 저장된 약정 스냅숏을 Work로 읽은 뒤의 Bean Validation과 응답 직렬화만 확인한다. 청구·심사·지급 판단은 대상이 아니다.
class WorkGroupOnlyClaimWorkTests {
	private ValidatorFactory validators;
	private final ObjectMapper json = JsonMapper.builder().findAndAddModules().build();

	@BeforeEach void open() { validators = Validation.buildDefaultValidatorFactory(); }
	@AfterEach void close() { validators.close(); }

	private static AdminClaimView.Work work(String type, WorkGroupId group) {
		return new AdminClaimView.Work(7001L, 123L, "2026-11-20T09:00:00+09:00", "2026-11-24", "GMT+9", "farm", "CABBAGE", type,
			"2026-11-24T08:00:00+09:00", "2026-11-24T17:00:00+09:00", null, null, 120000L,
			new BigDecimal("37.1"), new BigDecimal("127.1"), group);
	}
	private boolean valid(AdminClaimView.Work work) { return validators.getValidator().validate(work).isEmpty(); }

	@Test
	void nullWorkTypeNeedsWorkGroup() {
		assertThat(valid(work(null, WorkGroupId.OPEN_FIELD_HARVEST))).isTrue();
		assertThat(valid(work(null, null))).isFalse();
	}

	@Test
	void legacyCodeRulesUnchanged() {
		assertThat(valid(work("HARVEST", null))).isTrue();
		assertThat(valid(work("HARVEST", WorkGroupId.FACILITY_HARVEST))).isTrue();
		assertThat(valid(work("W".repeat(40), null))).isTrue();
		assertThat(valid(work("W".repeat(41), null))).isFalse();
		for (var blank : new String[] {"", " "}) {
			assertThat(valid(work(blank, null))).isFalse();
			assertThat(valid(work(blank, WorkGroupId.OPEN_FIELD_HARVEST))).isFalse();
		}
	}

	@Test
	void responseKeepsNullAndOriginalCodeWithoutExtraField() {
		var fresh = json.readTree(json.writeValueAsString(work(null, WorkGroupId.OPEN_FIELD_HARVEST).responseTime()));
		assertThat(fresh.get("agreedWorkTypeCode").isNull()).isTrue();
		assertThat(fresh.has("workTypeCompatible")).isFalse();
		var legacy = work(" HARVEST", null).responseTime();
		assertThat(legacy.agreedWorkTypeCode()).isEqualTo(" HARVEST");
	}
}
