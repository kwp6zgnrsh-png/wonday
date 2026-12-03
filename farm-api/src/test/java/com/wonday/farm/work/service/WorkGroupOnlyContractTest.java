package com.wonday.farm.work.service;

import static com.wonday.farm.work.testsupport.SelectionFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.entity.WorkScheduleRevision;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.exception.WorkSelectionException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

// 작업군 단일 선택(작업형태 nullable) 서버 계약 단위 테스트(검증자 작성, 2026-12-01).
// 요청 검증 → 공고 저장값 → 조건 이력·약정 복사 → 선정 조건 검사·조건 원문까지 엔티티 단위로 확인한다.
// 실제 DB(V17 적용, NOT NULL 해제)·HTTP 직렬화는 검증하지 않는다.
@DisplayName("작업군 단일 선택: 작업형태 nullable 서버 계약")
class WorkGroupOnlyContractTest {
	private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
	private static final JsonMapper JSON = JsonMapper.builder().build();

	@AfterAll
	static void close() { FACTORY.close(); }

	private static CreateJobPostingRequest request(String workTypeCode, String workGroupId) {
		return new CreateJobPostingRequest("[가상] 사과 수확", "가상 작업 내용", "FC03030100030103", workTypeCode, "가상 작업지 1",
			new BigDecimal("37.123456"), new BigDecimal("127.654321"), "GMT+9", 2, 120000L,
			List.of(new CreateJobPostingRequest.Schedule(DAY, DAY.atTime(9, 0), DAY.atTime(17, 0), null, null)), workGroupId, "41", "41500");
	}
	private static List<String> violations(CreateJobPostingRequest request) {
		return FACTORY.getValidator().validate(request).stream().map(v -> v.getPropertyPath().toString()).toList();
	}
	private static JobPosting saved(String workTypeCode, String workGroupId) {
		return new JobPosting(member(EMPLOYER, MemberRole.EMPLOYER), request(workTypeCode, workGroupId));
	}
	private static WorkSchedule open(String workTypeCode, String workGroupId) {
		var posting = saved(workTypeCode, workGroupId);
		ReflectionTestUtils.setField(posting, "id", POSTING);
		return schedule(posting, WorkSchedule.Status.OPEN, 3);
	}
	private static void incomplete(WorkSchedule schedule) {
		assertThatThrownBy(() -> SelectionTerms.requireConditions(schedule)).isInstanceOfSatisfying(WorkSelectionException.class,
			e -> assertThat(e.code()).isEqualTo("WORK_TERMS_UNAVAILABLE"));
	}

	@ParameterizedTest(name = "workTypeCode=[{0}]")
	@NullSource
	@ValueSource(strings = {"", " ", "\t\n", "W"})
	@DisplayName("요청: 작업형태 생략·null·빈 값·공백 허용(필수 아님), 기존 클라이언트 값도 허용")
	void optionalWorkType(String code) {
		assertThat(violations(request(code, "OPEN_FIELD_HARVEST"))).isEmpty();
	}

	@Test
	@DisplayName("요청: 작업형태 40자 허용·41자 거절(기존 길이 제한 유지)")
	void lengthLimitKept() {
		assertThat(violations(request("W".repeat(40), "OPEN_FIELD_HARVEST"))).isEmpty();
		assertThat(violations(request("W".repeat(41), "OPEN_FIELD_HARVEST"))).containsExactly("workTypeCode");
		assertThat(violations(request("W".repeat(41), null))).contains("workTypeCode");
	}

	@ParameterizedTest(name = "workGroupId=[{0}]")
	@NullSource
	@ValueSource(strings = {"", "HARVEST", "open_field_harvest"})
	@DisplayName("요청: 작업형태가 있어도 작업군 누락·허용값 외는 그대로 거절")
	void workGroupStillRequired(String group) {
		assertThat(violations(request("0058", group))).contains("workGroupId");
		assertThat(violations(request(null, group))).contains("workGroupId");
	}

	@ParameterizedTest(name = "workTypeCode=[{0}]")
	@NullSource
	@ValueSource(strings = {"", " ", "\t\n"})
	@DisplayName("저장: 생략·빈 값·Java isBlank 공백은 null로 저장, 작업군으로 작업형태를 추론하지 않음")
	void blankStoredAsNull(String code) {
		for (var group : List.of("OPEN_FIELD_HARVEST", "FACILITY_PESTICIDE_SPRAYING")) {
			var posting = saved(code, group);
			assertThat(posting.getWorkTypeCode()).isNull();
			assertThat(posting.getWorkGroupId()).isEqualTo(group);
		}
	}

	@Test
	@DisplayName("저장: 기존 클라이언트가 보낸 값은 원문 그대로(앞뒤 공백 포함) 보존")
	void legacyValueKept() {
		assertThat(saved("0058", "OPEN_FIELD_HARVEST").getWorkTypeCode()).isEqualTo("0058");
		assertThat(saved(" 0058 ", "OPEN_FIELD_HARVEST").getWorkTypeCode()).isEqualTo(" 0058 ");
	}

	@Test
	@DisplayName("복사: 신규 공고의 null은 조건 이력·약정에 null 그대로, 기존 값은 기존 값 그대로 복사")
	void copiedAsIs() {
		var fresh = open(null, "OPEN_FIELD_HARVEST");
		assertThat(WorkScheduleRevision.baseline(fresh, NOW_UTC).getWorkTypeCode()).isNull();
		assertThat(WorkScheduleRevision.baseline(fresh, NOW_UTC).getWorkGroupId()).isEqualTo("OPEN_FIELD_HARVEST");
		var freshAgreement = new WorkAssignment(APPLICATION, fresh, NOW_UTC);
		assertThat(freshAgreement.getAgreedWorkTypeCode()).isNull();
		assertThat(freshAgreement.getAgreedWorkGroupId()).isEqualTo("OPEN_FIELD_HARVEST");

		var legacy = open("0003", "OPEN_FIELD_HARVEST");
		assertThat(WorkScheduleRevision.baseline(legacy, NOW_UTC).getWorkTypeCode()).isEqualTo("0003");
		assertThat(new WorkAssignment(APPLICATION, legacy, NOW_UTC).getAgreedWorkTypeCode()).isEqualTo("0003");
	}

	@Test
	@DisplayName("선정·조건 재확인: 유효 작업군이면 작업형태 없이 통과, 작업군도 없거나 허용값 외면 기존처럼 거절")
	void selectionConditions() {
		assertThatCode(() -> SelectionTerms.requireConditions(open(null, "OPEN_FIELD_HARVEST"))).doesNotThrowAnyException();
		assertThatCode(() -> SelectionTerms.requireConditions(open("0003", "OPEN_FIELD_HARVEST"))).doesNotThrowAnyException();
		for (var group : new String[] {null, "", "OTHER"}) {
			var schedule = open(null, "OPEN_FIELD_HARVEST");
			ReflectionTestUtils.setField(schedule.getJobPosting(), "workGroupId", group);
			incomplete(schedule);
			var blank = open(null, "OPEN_FIELD_HARVEST");
			ReflectionTestUtils.setField(blank.getJobPosting(), "workTypeCode", " ");
			ReflectionTestUtils.setField(blank.getJobPosting(), "workGroupId", group);
			incomplete(blank);
		}
		// 기존 작업형태가 있고 작업군이 없는 과거 공고는 기존처럼 통과(작업군 소급 요구 없음)
		var legacy = open("0003", "OPEN_FIELD_HARVEST");
		ReflectionTestUtils.setField(legacy.getJobPosting(), "workGroupId", null);
		assertThatCode(() -> SelectionTerms.requireConditions(legacy)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("조건 원문: 신규는 workTypeCode null을 명시, 기존 값은 그대로")
	void snapshot() {
		var fresh = JSON.readTree(SelectionTerms.snapshot(open(null, "FACILITY_HARVEST"), JSON));
		assertThat(fresh.has("workTypeCode")).isTrue();
		assertThat(fresh.get("workTypeCode").isNull()).isTrue();
		assertThat(fresh.get("workGroupId").asString()).isEqualTo("FACILITY_HARVEST");
		var legacy = JSON.readTree(SelectionTerms.snapshot(open("0003", "FACILITY_HARVEST"), JSON));
		assertThat(legacy.get("workTypeCode").asString()).isEqualTo("0003");
	}
}
