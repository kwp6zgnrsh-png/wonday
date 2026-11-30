package com.wonday.farm.job.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;

import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.exception.JobPostingException;
import com.wonday.farm.job.testsupport.JobPostingFixtures;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

// 작업군 허용값 검사. 실제 WorkGroupValidator와 JobPosting.updateWorkGroup을 실행한다.
@DisplayName("작업군 허용값 검사")
class WorkGroupValidatorTest {
	static final String[] ALLOWED = {"OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
		"FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"};

	@Test
	@DisplayName("허용값은 정확히 여섯 문자열이고, 정규식도 같은 여섯 값만 전체 일치한다")
	void allowedValuesAreExactlySix() {
		assertThat(WorkGroupValidator.VALUES).containsExactlyInAnyOrder(ALLOWED);
		for (String value : ALLOWED) assertThat(value.matches(WorkGroupValidator.PATTERN)).isTrue();
		for (String value : Set.of(" OPEN_FIELD_HARVEST", "OPEN_FIELD_HARVEST ", "open_field_harvest", "OPEN_FIELD", "HARVEST",
				"OPEN_FIELD_HARVEST|FACILITY_HARVEST", "")) {
			assertThat(value.matches(WorkGroupValidator.PATTERN)).as(value).isFalse();
		}
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
		"FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"})
	@DisplayName("여섯 허용값은 통과")
	void allowedValuePasses(String value) {
		assertThatCode(() -> WorkGroupValidator.require(value)).doesNotThrowAnyException();
	}

	@ParameterizedTest(name = "[{0}]")
	@NullSource
	@ValueSource(strings = {"", " ", "\t", "open_field_harvest", "Open_Field_Harvest", " OPEN_FIELD_HARVEST",
		"OPEN_FIELD_HARVEST ", "OPEN_FIELD_HARVEST\n", "OPEN-FIELD-HARVEST", "UNKNOWN", "OPEN_FIELD", "ＯPEN_FIELD_HARVEST"})
	@DisplayName("null·빈 값·공백·소문자·앞뒤 공백·허용값 외 → INVALID_WORK_GROUP(workGroupId), 보정하지 않음")
	void invalidValueIsRejected(String value) {
		assertThatThrownBy(() -> WorkGroupValidator.require(value)).isInstanceOfSatisfying(JobPostingException.class, e -> {
			assertThat(e.code()).isEqualTo("INVALID_WORK_GROUP");
			assertThat(e.field()).isEqualTo("workGroupId");
		});
	}

	@Test
	@DisplayName("엔티티 직접 변경도 허용값만 받고, 거절 시 기존 값을 유지한다")
	void entityUpdateUsesSameRule() {
		var posting = new JobPosting(new Member("e", "h", "가상 고용주", MemberRole.EMPLOYER),
			JobPostingFixtures.request("GMT+9", JobPostingFixtures.defaultSchedule()));
		posting.updateWorkGroup("FACILITY_HARVEST");
		assertThat(posting.getWorkGroupId()).isEqualTo("FACILITY_HARVEST");
		for (String bad : new String[] {null, "facility_harvest", " FACILITY_HARVEST", "UNKNOWN"}) {
			assertThatThrownBy(() -> posting.updateWorkGroup(bad)).isInstanceOf(JobPostingException.class);
			assertThat(posting.getWorkGroupId()).isEqualTo("FACILITY_HARVEST");
		}
	}
}
