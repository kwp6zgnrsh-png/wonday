package com.wonday.farm.application.service;

import static com.wonday.farm.application.testsupport.MyApplicationRows.assignment;
import static com.wonday.farm.application.testsupport.MyApplicationRows.revision;
import static com.wonday.farm.application.testsupport.MyApplicationRows.row;
import static org.assertj.core.api.Assertions.assertThat;

import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

// 내 지원 카드·조건 비교에서 작업형태 null의 의미(검증자 작성, 2026-12-01).
// 유효 작업군 + 작업형태 null = 신규 공고의 의도적 생략, 작업군도 없거나 허용값 외 = 과거 기록의 불확실성 유지.
@DisplayName("작업군 단일 선택: 내 지원 조건의 작업형태 null 처리")
class WorkGroupOnlyConditionMapperTest {
	private final ApplicationConditionMapper mapper = new ApplicationConditionMapper(new AgriculturalCodeCatalog());

	@Test
	@DisplayName("최신 조건(확정 전): 작업군이 있으면 작업형태 null은 불완전이 아님, 최신·카드 모두 AVAILABLE")
	void latestIntentionalOmission() {
		var card = mapper.item(row(v -> v.put("workTypeCode", null))).cardSummary();
		assertThat(card.workTypeCode()).isNull();
		assertThat(card.workTypeName()).isNull();
		assertThat(card.unavailableFields()).doesNotContain("workTypeCode");
		assertThat(card.availability()).isEqualTo("AVAILABLE");
		var detail = mapper.detail(row(v -> v.put("workTypeCode", null)));
		assertThat(detail.latestConditions().unavailableFields()).doesNotContain("workTypeCode");
		assertThat(detail.unavailableComparisonFields()).doesNotContain("workTypeCode");
		assertThat(detail.changedFields()).doesNotContain("workTypeCode");
	}

	@ParameterizedTest(name = "workGroupId=[{0}]")
	@NullSource
	@ValueSource(strings = {"", "OTHER"})
	@DisplayName("최신 조건: 작업형태·유효 작업군이 모두 없으면 workTypeCode 불확실성 유지")
	void latestMissingBoth(String group) {
		var card = mapper.item(row(v -> { v.put("workTypeCode", null); v.put("workGroupId", group); })).cardSummary();
		assertThat(card.unavailableFields()).contains("workTypeCode");
		assertThat(card.availability()).isEqualTo("PARTIAL");
		var latest = mapper.detail(row(v -> { v.put("workTypeCode", null); v.put("workGroupId", group); })).latestConditions();
		assertThat(latest.unavailableFields()).contains("workTypeCode");
	}

	@Test
	@DisplayName("약정: 신규 약정(작업형태 null + 작업군)은 AGREED·AVAILABLE, 작업형태를 다른 값으로 채우지 않음")
	void agreedIntentionalOmission() {
		var card = mapper.item(row(v -> { assignment(v); v.put("agreedWorkTypeCode", null); })).cardSummary();
		assertThat(card.source()).isEqualTo("AGREED");
		assertThat(card.availability()).isEqualTo("AVAILABLE");
		assertThat(card.workTypeCode()).isNull();
		assertThat(card.unavailableFields()).isEmpty();
	}

	@Test
	@DisplayName("약정: 작업형태·작업군이 모두 없는 과거 약정은 두 항목 모두 확인 불가, 최신 공고 값으로 소급하지 않음")
	void agreedMissingBoth() {
		var card = mapper.item(row(v -> { assignment(v); v.put("agreedWorkTypeCode", null); v.put("agreedWorkGroupId", null); })).cardSummary();
		assertThat(card.availability()).isEqualTo("PARTIAL");
		assertThat(card.unavailableFields()).containsExactlyInAnyOrder("workTypeCode", "workGroupId");
		assertThat(card.workTypeCode()).isNull();
		assertThat(card.workGroupId()).isNull();
	}

	@Test
	@DisplayName("지원 당시 이력: 이력의 작업형태 null + 작업군은 정상, 둘 다 없으면 불확실성 유지")
	void appliedRevision() {
		var fresh = mapper.detail(row(v -> { revision(v); v.put("revisionWorkTypeCode", null); })).appliedConditions();
		assertThat(fresh.unavailableFields()).doesNotContain("workTypeCode");
		var legacy = mapper.detail(row(v -> { revision(v); v.put("revisionWorkTypeCode", null); v.put("revisionWorkGroupId", null); })).appliedConditions();
		assertThat(legacy.unavailableFields()).contains("workTypeCode", "workGroupId");
	}

	@Test
	@DisplayName("기존 작업형태 코드는 그대로 조회·표시(작업군이 있어도 지우지 않음)")
	void legacyCodeKept() {
		var card = mapper.item(row()).cardSummary();
		assertThat(card.workTypeCode()).isNotNull();
		var agreed = mapper.item(row(v -> assignment(v))).cardSummary();
		assertThat(agreed.workTypeCode()).isNotNull();
	}
}
