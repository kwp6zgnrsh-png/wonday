package com.wonday.farm.application.service;

import static com.wonday.farm.application.testsupport.MyApplicationRows.assignment;
import static com.wonday.farm.application.testsupport.MyApplicationRows.revision;
import static com.wonday.farm.application.testsupport.MyApplicationRows.row;
import static org.assertj.core.api.Assertions.assertThat;

import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// APP-04·WORK-01이 공유하는 조건 비교 매퍼의 workGroupId. 실제 매퍼 + 가상 조회 행(SQL 결과 아님).
@DisplayName("조건 비교의 작업군")
class ApplicationConditionMapperWorkGroupTest {
	private final ApplicationConditionMapper mapper = new ApplicationConditionMapper(new AgriculturalCodeCatalog());

	@Test
	@DisplayName("작업군 변경 후(지원 v3 이력 → 최신 v4): changedFields에 workGroupId, 지원·최신 조건에 각각의 값")
	void changedWorkGroup() {
		var detail = mapper.detail(row(v -> {
			revision(v);
			v.put("workGroupId", "FACILITY_HARVEST");
			v.put("latestTermsVersion", 4);
		}));
		assertThat(detail.conditionComparisonStatus()).isEqualTo("CHANGED");
		assertThat(detail.appliedConditions().workGroupId()).isEqualTo("OPEN_FIELD_HARVEST");
		assertThat(detail.latestConditions().workGroupId()).isEqualTo("FACILITY_HARVEST");
		assertThat(detail.changedFields()).contains("workGroupId");
	}

	@Test
	@DisplayName("같은 버전·같은 작업군이면 changedFields에 없음")
	void unchanged() {
		var detail = mapper.detail(row());
		assertThat(detail.changedFields()).doesNotContain("workGroupId");
		assertThat(detail.latestConditions().workGroupId()).isEqualTo("OPEN_FIELD_HARVEST");
	}

	@Test
	@DisplayName("V16 이전 이력(작업군 null): 최신 값으로 채우지 않고 확인 불가(unavailable)·비교 미완료, 변경으로 단정하지 않음")
	void unknownPastGroup() {
		var detail = mapper.detail(row(v -> {
			revision(v);
			v.put("revisionWorkGroupId", null);
			v.put("latestTermsVersion", 4);
		}));
		assertThat(detail.appliedConditions().workGroupId()).isNull();
		assertThat(detail.appliedConditions().unavailableFields()).contains("workGroupId");
		assertThat(detail.unavailableComparisonFields()).contains("workGroupId");
		assertThat(detail.changedFields()).doesNotContain("workGroupId");
		assertThat(detail.comparisonComplete()).isFalse();
	}

	@Test
	@DisplayName("기존 공고 작업군 null: 최신 조건도 확인 불가로 표시")
	void legacyLatestNull() {
		var detail = mapper.detail(row(v -> v.put("workGroupId", null)));
		assertThat(detail.latestConditions().workGroupId()).isNull();
		assertThat(detail.latestConditions().unavailableFields()).contains("workGroupId");
	}

	@Test
	@DisplayName("확정 약정: 저장된 agreedWorkGroupId를 표시, 현재 공고 값으로 대체하지 않음, null이면 누락 필드")
	void agreedConditions() {
		var detail = mapper.detail(row(v -> { assignment(v); v.put("workGroupId", "FACILITY_HARVEST"); }));
		assertThat(detail.assignment().agreedConditions().workGroupId()).isEqualTo("OPEN_FIELD_HARVEST");

		var legacy = mapper.detail(row(v -> { assignment(v); v.put("agreedWorkGroupId", null); }));
		assertThat(legacy.assignment().agreedConditions().workGroupId()).isNull();
		assertThat(legacy.assignment().agreedConditions().unavailableFields()).contains("workGroupId");
	}
	// 2026-12-01 APP-04 프런트 연결(검증자 추가): 목록 카드 요약의 작업군 출처.
	@Test
	@DisplayName("카드 요약: 약정 작업군을 쓰고, 약정 작업군이 null이면 공고 작업군으로 채우지 않음")
	void cardSummaryAgreedWorkGroup() {
		var agreed = mapper.item(row(v -> { assignment(v); v.put("workGroupId", "FACILITY_HARVEST"); })).cardSummary();
		assertThat(agreed.source()).isEqualTo("AGREED");
		assertThat(agreed.workGroupId()).isEqualTo("OPEN_FIELD_HARVEST");

		var missing = mapper.item(row(v -> { assignment(v); v.put("agreedWorkGroupId", null); v.put("workGroupId", "FACILITY_HARVEST"); })).cardSummary();
		assertThat(missing.workGroupId()).isNull();
		assertThat(missing.unavailableFields()).contains("workGroupId");
	}

	@Test
	@DisplayName("카드 요약: 확정 전에는 최신 공고 작업군, 공고 작업군 null이면 확인 불가")
	void cardSummaryLatestWorkGroup() {
		assertThat(mapper.item(row(v -> v.put("workGroupId", "FACILITY_HARVEST"))).cardSummary().workGroupId()).isEqualTo("FACILITY_HARVEST");
		var legacy = mapper.item(row(v -> { revision(v); v.put("workGroupId", null); })).cardSummary();
		assertThat(legacy.source()).isEqualTo("LATEST");
		assertThat(legacy.workGroupId()).isNull();
		assertThat(legacy.unavailableFields()).contains("workGroupId");
	}
}
