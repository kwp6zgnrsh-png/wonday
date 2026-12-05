package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import com.wonday.farm.reference.SearchRegionCatalog;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

// 검색 조건 해석과 DB 후보 조건 구성 단위 테스트(검증자 작성, 2026-12-03).
// Criteria API는 mock이다. 실제 SQL·문자셋 정렬 규칙·EXISTS 결과는 검증하지 않는다(미실행 통합 범위).
@DisplayName("공고 서버 검색 조건")
class JobPostingSearchRulesTest {
	private static final LocalDateTime EARLIEST = LocalDateTime.parse("2026-12-01T00:00:00");

	private static JobPostingSearch q(String q) { return JobPostingSearch.parse(null, null, null, null, null, null, q); }
	private static JobPostingSearch time(String a, String b) { return JobPostingSearch.parse(null, null, null, null, a, b, null); }

	private static WorkSchedule row(String date, String start, String end) {
		var row = mock(WorkSchedule.class);
		when(row.getWorkDate()).thenReturn(LocalDate.parse(date));
		when(row.getPlannedStartAt()).thenReturn(start == null ? null : LocalDateTime.parse(start));
		when(row.getPlannedEndAt()).thenReturn(end == null ? null : LocalDateTime.parse(end));
		return row;
	}

	private static void rejected(String field, Runnable call) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(WorkerJobPostingException.class, e -> {
			assertThat(e.status().value()).isEqualTo(400);
			assertThat(e.code()).isEqualTo("INVALID_SEARCH");
			assertThat(e.field()).isEqualTo(field);
		});
	}

	@Test
	@DisplayName("아무 조건도 없으면 비활성, 조건 하나라도 있으면 활성")
	void active() {
		assertThat(JobPostingSearch.empty().active()).isFalse();
		assertThat(JobPostingSearch.parse(List.of(), List.of(), List.of(), List.of(), "", "", " \t　 ").active()).isFalse();
		assertThat(JobPostingSearch.parse(List.of("41"), null, null, null, null, null, null).active()).isTrue();
		assertThat(JobPostingSearch.parse(null, List.of("A1"), null, null, null, null, null).active()).isTrue();
		assertThat(JobPostingSearch.parse(null, null, List.of("OPEN_FIELD_HARVEST"), null, null, null, null).active()).isTrue();
		assertThat(JobPostingSearch.parse(null, null, null, List.of("2026-12-20"), null, null, null).active()).isTrue();
		assertThat(time("09:00", null).active()).isTrue();
		assertThat(time(null, "18:00").active()).isTrue();
		assertThat(q("사과").active()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(ints = {0x09, 0x0a, 0x0b, 0x85, 0xa0, 0x1680, 0x2003, 0x2028, 0x2029, 0x202f, 0x205f, 0x3000, 0xfeff})
	@DisplayName("Unicode 공백은 모두 단어 구분으로 정리한다")
	void unicodeSpaces(int code) {
		String space = Character.toString(code);
		assertThat(q(space + "사과" + space + space + "수확" + space).words()).containsExactly("사과", "수확");
		assertThat(q(space.repeat(150)).active()).isFalse();
	}

	@Test
	@DisplayName("정리·소문자·중복 제거 뒤에 글자 수와 단어 수를 센다")
	void limitsAfterCleaning() {
		assertThat(q("Apple APPLE apple " + "apple ".repeat(60)).words()).containsExactly("apple");
		assertThat(q("a b c d e f g h i j A B C").words()).hasSize(10);
		rejected("q", () -> q("a b c d e f g h i j k"));
		assertThat(q("가".repeat(49) + " " + "나".repeat(50)).words()).hasSize(2); // 구분 공백 포함 100자
		rejected("q", () -> q("가".repeat(50) + " " + "나".repeat(50)));
		assertThat(q("😀".repeat(100)).words()).hasSize(1);
		rejected("q", () -> q("😀".repeat(101)));
	}

	@Test
	@DisplayName("특수문자는 단어 그대로 보존한다")
	void literalWords() {
		assertThat(q("100% a_b \\ ' \" [x] --").words()).containsExactly("100%", "a_b", "\\", "'", "\"", "[x]", "--");
	}

	@ParameterizedTest
	@ValueSource(strings = {"4", "411", "4150", "415000", "4a", "00", "99999", "４１", "41 ", "경기"})
	@DisplayName("목록에 없는 지역 코드는 400")
	void unknownRegions(String code) { rejected("regions", () -> JobPostingSearch.parse(List.of(code), null, null, null, null, null, null)); }

	@ParameterizedTest
	@ValueSource(strings = {"2026-2-3", "2026-02-30", "0000-01-01", "20261220", "2026-12-20T00:00", "+2026-12-20", "２０２６-12-20"})
	@DisplayName("근무일 형식 오류는 400")
	void badDates(String date) { rejected("dates", () -> JobPostingSearch.parse(null, null, null, List.of(date), null, null, null)); }

	@ParameterizedTest
	@ValueSource(strings = {"9:00", "24:00", "09:60", "09:00:00", "0900", " ", "ab:cd"})
	@DisplayName("시간 형식 오류는 400")
	void badTimes(String value) {
		rejected("startTime", () -> time(value, null));
		rejected("endTime", () -> time(null, value));
	}

	@ParameterizedTest
	@CsvSource({"09:00,09:00", "17:00,09:00", "23:59,00:00"})
	@DisplayName("시작이 종료보다 빠르지 않으면 400")
	void badRange(String a, String b) { rejected("startTime", () -> time(a, b)); }

	@Test
	@DisplayName("품목 형식·작업군·개수·빈 값 오류는 400")
	void badLists() {
		rejected("cropCodes", () -> JobPostingSearch.parse(null, List.of("A-1"), null, null, null, null, null));
		rejected("cropCodes", () -> JobPostingSearch.parse(null, List.of("A".repeat(41)), null, null, null, null, null));
		rejected("workGroupIds", () -> JobPostingSearch.parse(null, null, List.of("0058"), null, null, null, null));
		rejected("workGroupIds", () -> JobPostingSearch.parse(null, null, Collections.nCopies(7, "OPEN_FIELD_HARVEST"), null, null, null, null));
		rejected("regions", () -> JobPostingSearch.parse(Collections.nCopies(101, "41"), null, null, null, null, null, null));
		rejected("cropCodes", () -> JobPostingSearch.parse(null, Collections.nCopies(101, "A"), null, null, null, null, null));
		rejected("dates", () -> JobPostingSearch.parse(null, null, null, Collections.nCopies(367, "2026-12-20"), null, null, null));
		rejected("regions", () -> JobPostingSearch.parse(List.of(" "), null, null, null, null, null, null));
		rejected("dates", () -> JobPostingSearch.parse(null, null, null, Collections.singletonList(null), null, null, null));
	}

	@Test
	@DisplayName("시도 전체는 자기 하위만 정리하고 다른 시도의 하위는 남긴다")
	void provinceCollapse() {
		assertThat(JobPostingSearch.parse(List.of("41500", "11110", "41", "41"), null, null, null, null, null, null).regions())
			.containsExactlyInAnyOrder("41", "11110");
	}

	@Test
	@DisplayName("한쪽 시간만 있으면 그 경계만 적용한다(경계 포함)")
	void oneSidedTime() {
		var day = row("2026-12-20", "2026-12-20T09:00", "2026-12-20T18:00");
		assertThat(time("09:00", null).matches(day)).isTrue();
		assertThat(time("09:01", null).matches(day)).isFalse();
		assertThat(time(null, "18:00").matches(day)).isTrue();
		assertThat(time(null, "17:59").matches(day)).isFalse();
		assertThat(time("09:00", "18:00").matches(day)).isTrue();
		assertThat(time("08:00", "17:00").matches(day)).isFalse();
		assertThat(time("10:00", "19:00").matches(day)).isFalse();
	}

	@Test
	@DisplayName("다음 날 끝나는 일정은 시각만 잘라 비교하지 않는다")
	void overnight() {
		var night = row("2026-12-20", "2026-12-20T22:00", "2026-12-21T06:00");
		assertThat(time(null, "23:59").matches(night)).isFalse();
		assertThat(time(null, "06:00").matches(night)).isFalse();
		assertThat(time("20:00", "23:00").matches(night)).isFalse();
		assertThat(time("22:00", null).matches(night)).isTrue();
		var midnight = row("2026-12-20", "2026-12-20T18:00", "2026-12-21T00:00");
		assertThat(time(null, "23:59").matches(midnight)).isFalse();
		assertThat(time(null, "00:00").matches(midnight)).isFalse();
	}

	@Test
	@DisplayName("초 단위가 남는 종료·시작 값도 반올림하지 않는다")
	void seconds() {
		assertThat(time(null, "18:00").matches(row("2026-12-20", "2026-12-20T09:00", "2026-12-20T18:00:01"))).isFalse();
		assertThat(time("09:00", null).matches(row("2026-12-20", "2026-12-20T08:59:59", "2026-12-20T18:00"))).isFalse();
	}

	@Test
	@DisplayName("시각이 비어 있는 일정은 해당 경계 검색에 일치하지 않는다")
	void missingTimes() {
		var none = row("2026-12-20", null, null);
		assertThat(time("09:00", null).matches(none)).isFalse();
		assertThat(time(null, "18:00").matches(none)).isFalse();
		assertThat(q("사과").matches(none)).isTrue();
	}

	@Test
	@DisplayName("날짜는 OR이며 시간과 같은 일정에서 함께 만족해야 한다")
	void datesOr() {
		var s = JobPostingSearch.parse(null, null, null, List.of("2026-12-20", "2026-12-21"), "10:00", null, null);
		assertThat(s.matches(row("2026-12-20", "2026-12-20T09:00", "2026-12-20T18:00"))).isFalse();
		assertThat(s.matches(row("2026-12-21", "2026-12-21T10:00", "2026-12-21T18:00"))).isTrue();
		assertThat(s.matches(row("2026-12-22", "2026-12-22T10:00", "2026-12-22T18:00"))).isFalse();
	}

	// ── DB 후보 조건 ──
	@SuppressWarnings("unchecked")
	private static final class Criteria {
		final Root<JobPosting> root = mock(Root.class, RETURNS_DEEP_STUBS);
		final CriteriaQuery<?> query = mock(CriteriaQuery.class);
		final CriteriaBuilder cb = mock(org.hibernate.query.criteria.HibernateCriteriaBuilder.class);
		final Subquery<Long> sub = mock(Subquery.class);
		final Root<WorkSchedule> schedule = mock(Root.class, RETURNS_DEEP_STUBS);
		final Path<Object> province = mock(Path.class), district = mock(Path.class), crop = mock(Path.class), group = mock(Path.class),
			id = mock(Path.class), title = mock(Path.class), description = mock(Path.class), location = mock(Path.class),
			status = mock(Path.class), start = mock(Path.class), date = mock(Path.class), posting = mock(Path.class);
		final org.hibernate.query.criteria.JpaFunction<String> lowered = mock(org.hibernate.query.criteria.JpaFunction.class);

		Criteria(JobPostingSearch search, Long beforeId) {
			when(root.get("provinceCode")).thenReturn(province);
			when(root.get("districtCode")).thenReturn(district);
			when(root.get("cropCode")).thenReturn(crop);
			when(root.get("workGroupId")).thenReturn(group);
			when(root.get("id")).thenReturn(id);
			when(root.get("title")).thenReturn(title);
			when(root.get("description")).thenReturn(description);
			when(root.get("workLocation")).thenReturn(location);
			when(schedule.get("status")).thenReturn(status);
			when(schedule.get("plannedStartAt")).thenReturn(start);
			when(schedule.get("workDate")).thenReturn(date);
			when(schedule.get("jobPosting")).thenReturn(posting);
			when(query.subquery(Long.class)).thenReturn(sub);
			when(sub.from(WorkSchedule.class)).thenReturn(schedule);
			when(sub.select(any())).thenReturn(sub);
			when(cb.lower(any())).thenReturn(lowered);
			org.mockito.Mockito.clearInvocations(root, schedule);
			search.candidates(beforeId, EARLIEST).toPredicate(root, query, cb);
		}
	}

	@Test
	@DisplayName("검색어는 LIKE 없이 단어마다 제목·작업 내용·주소의 문자 위치 조건 OR로 만든다")
	void wordsUseLocate() {
		var c = new Criteria(q("100% A_B"), null);
		verify(c.cb, times(3)).locate(c.lowered, "100%");
		verify(c.cb, times(3)).locate(c.lowered, "a_b");
		verify(c.cb, never()).like(any(), anyString());
		verify(c.root, times(2)).get("title");
		verify(c.root, times(2)).get("description");
		verify(c.root, times(2)).get("workLocation");
	}

	@Test
	@DisplayName("지역은 시도 일치 또는 일반구를 포함한 시군구 목록 OR, 품목·작업군은 IN")
	void regionsCropsGroups() {
		var c = new Criteria(JobPostingSearch.parse(List.of("11", "41110"), List.of("A", "B"),
			List.of("OPEN_FIELD_HARVEST", "FACILITY_HARVEST"), null, null, null, null), null);
		verify(c.cb).equal(c.province, "11");
		verify(c.district).in(SearchRegionCatalog.coveredDistricts("41110"));
		verify(c.crop).in(Set.of("A", "B"));
		verify(c.group).in(Set.of("OPEN_FIELD_HARVEST", "FACILITY_HARVEST"));
		verify(c.cb, times(2)).or(any(Predicate[].class));
		verify(c.cb).isNull(c.province);
		verify(c.cb).isNull(c.district);
	}

	@Test
	@DisplayName("모집 중이며 시작 하한 이후인 일정이 있는 공고만 후보이고 날짜 조건은 같은 일정에 붙는다")
	@SuppressWarnings({"unchecked", "rawtypes"})
	void scheduleExists() {
		var c = new Criteria(JobPostingSearch.parse(null, null, null, List.of("2026-12-20"), null, null, null), 50L);
		verify(c.cb).equal(c.status, WorkSchedule.Status.OPEN);
		verify(c.cb).greaterThan((Expression) c.start, (Comparable) EARLIEST);
		verify(c.cb).lessThan((Expression) c.id, (Comparable) 50L);
		verify(c.date).in(Set.of(LocalDate.parse("2026-12-20")));
		verify(c.cb).equal(c.posting, c.root);
		verify(c.cb).exists(c.sub);
	}

	@Test
	@DisplayName("선택하지 않은 항목은 조건을 만들지 않는다(지역이 없는 기존 공고도 후보)")
	void unselectedAddsNothing() {
		var c = new Criteria(q("사과"), null);
		for (String name : List.of("provinceCode", "districtCode", "cropCode", "workGroupId", "id")) verify(c.root, never()).get(eq(name));
		verify(c.schedule, never()).get(eq("workDate"));
	}
}
