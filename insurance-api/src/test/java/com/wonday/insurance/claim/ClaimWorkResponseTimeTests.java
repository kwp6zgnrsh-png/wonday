package com.wonday.insurance.claim;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import com.wonday.insurance.work.WorkGroupId;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class ClaimWorkResponseTimeTests {
	private final ObjectMapper json = new ObjectMapper();
	@Test void onlyKnownTimesChangeInAnIndependentResponseCopy() {
		var original = json.createObjectNode().put("confirmedAt", "2026-11-28T18:00:00.123456Z")
			.put("agreedWorkDate", "2026-11-28").put("agreedTimeZone", "GMT+9")
			.put("otherText", "2026-11-28T18:00:00Z").putNull("agreedBreakStartAt");
		var response = ClaimWorkResponseTime.gmt9(original);
		assertThat(response).isNotSameAs(original);
		assertThat(response.get("confirmedAt").stringValue()).isEqualTo("2026-11-29T03:00:00.123456+09:00");
		assertThat(original.get("confirmedAt").stringValue()).isEqualTo("2026-11-28T18:00:00.123456Z");
		assertThat(response.get("agreedWorkDate")).isEqualTo(original.get("agreedWorkDate"));
		assertThat(response.get("agreedTimeZone")).isEqualTo(original.get("agreedTimeZone"));
		assertThat(response.get("otherText")).isEqualTo(original.get("otherText"));
		assertThat(response.get("agreedBreakStartAt").isNull()).isTrue();
		assertThat(response.has("agreedBreakEndAt")).isFalse();
	}
	@Test void invalidStoredTimesFailWithoutKeepingTheOriginalValueInTheException() {
		for (String value : new String[]{"[]", "{\"confirmedAt\":\"private-invalid-time\"}", "{\"agreedStartAt\":123}"}) {
			assertThatThrownBy(() -> ClaimWorkResponseTime.gmt9(json.readTree(value)))
				.isInstanceOf(ResponseStatusException.class).hasMessageNotContaining("private-invalid-time").hasNoCause();
		}
	}
	@ParameterizedTest @EnumSource(WorkGroupId.class)
	void groupSurvivesTimeConversionWithoutMutatingStoredSnapshot(WorkGroupId group) {
		var stored = json.createObjectNode().put("agreedWorkGroupId", group.name());
		assertThat(ClaimWorkResponseTime.gmt9(stored).get("agreedWorkGroupId").stringValue()).isEqualTo(group.name());
		assertThat(stored.get("agreedWorkGroupId").stringValue()).isEqualTo(group.name());
	}
	@Test void missingGroupIsExplicitNullOnlyInTheResponse() {
		var stored = json.createObjectNode();
		assertThat(ClaimWorkResponseTime.gmt9(stored).get("agreedWorkGroupId").isNull()).isTrue();
		assertThat(stored.has("agreedWorkGroupId")).isFalse();
		stored.putNull("agreedWorkGroupId");
		assertThat(ClaimWorkResponseTime.gmt9(stored).get("agreedWorkGroupId").isNull()).isTrue();
	}
	@ParameterizedTest @ValueSource(strings = {"\"\"", "\"UNKNOWN\"", "0", "true", "[]", "{}"})
	void invalidGroupInStoredSnapshotFailsWithoutLeakingTheSnapshot(String raw) {
		var stored = json.createObjectNode().put("identityNumber", "private-data");
		stored.set("agreedWorkGroupId", json.readTree(raw));
		assertThatThrownBy(() -> ClaimWorkResponseTime.gmt9(stored))
			.isInstanceOf(ResponseStatusException.class).hasMessageNotContaining("private-data").hasNoCause();
	}
}
