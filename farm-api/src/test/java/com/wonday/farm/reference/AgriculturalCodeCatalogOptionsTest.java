package com.wonday.farm.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Comparator;
import java.util.List;

import com.wonday.farm.reference.AgriculturalCodeCatalog.CodeOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// 2026-12-01 farm-job-create 검증(검증자 작성). 실제 classpath의 reference/*.json만 읽는다(DB·외부 파일 없음).
// 기존 이름 조회 계약은 AgriculturalCodeCatalogTest가 그대로 보호한다.
@DisplayName("작목·공통 작업 코드 사전의 등록 선택지")
class AgriculturalCodeCatalogOptionsTest {
	private static final AgriculturalCodeCatalog CODES = new AgriculturalCodeCatalog();

	@Test
	@DisplayName("선택지는 리소스 항목 수(작목 242·작업 75)를 그대로 담고 코드가 중복되지 않는다")
	void optionCountsAndUniqueCodes() {
		assertThat(CODES.cropOptions()).hasSize(242);
		assertThat(CODES.workTypeOptions()).hasSize(75);
		assertThat(CODES.cropOptions().stream().map(CodeOption::code).distinct()).hasSize(242);
		assertThat(CODES.workTypeOptions().stream().map(CodeOption::code).distinct()).hasSize(75);
	}

	@Test
	@DisplayName("각 선택지의 이름은 기존 cropName·workTypeName 조회 결과와 같다(이름 조회 호환)")
	void namesMatchLegacyLookup() {
		CODES.cropOptions().forEach(option -> assertThat(CODES.cropName(option.code())).as(option.code()).isEqualTo(option.name()));
		CODES.workTypeOptions().forEach(option -> assertThat(CODES.workTypeName(option.code())).as(option.code()).isEqualTo(option.name()));
		assertThat(CODES.cropOptions()).contains(new CodeOption("VC02100100100102", "노지가을배추"));
		assertThat(CODES.workTypeOptions()).contains(new CodeOption("0058", "수확"));
	}

	@Test
	@DisplayName("코드 문자열 오름차순으로 정렬되고, 선행 0을 포함한 원문 코드를 그대로 노출한다")
	void sortedByRawCode() {
		assertThat(CODES.cropOptions()).isSortedAccordingTo(Comparator.comparing(CodeOption::code));
		assertThat(CODES.workTypeOptions()).isSortedAccordingTo(Comparator.comparing(CodeOption::code));
		assertThat(CODES.workTypeOptions().getFirst().code()).isEqualTo("0001");
		assertThat(CODES.workTypeOptions()).allMatch(option -> option.code().matches("[0-9]{4}"));
	}

	@Test
	@DisplayName("두 사전을 섞지 않는다(작업 코드가 품목 선택지에 없음)")
	void dictionariesAreSeparate() {
		assertThat(CODES.cropOptions()).noneMatch(option -> option.code().equals("0058"));
		assertThat(CODES.workTypeOptions()).noneMatch(option -> option.code().equals("VC02100100100102"));
	}

	@Test
	@DisplayName("반환 목록은 수정할 수 없다(호출자가 사전을 바꾸지 못함)")
	void optionsAreUnmodifiable() {
		List<CodeOption> crops = CODES.cropOptions();
		assertThatThrownBy(() -> crops.add(new CodeOption("X", "임의 품목"))).isInstanceOf(UnsupportedOperationException.class);
		assertThat(CODES.cropOptions()).hasSize(242);
	}
}
