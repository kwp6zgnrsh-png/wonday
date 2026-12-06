package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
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
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("코드 없는 기존 공고의 시도 주소 보조 검색")
class LegacySearchRegionTest {
    @ParameterizedTest
    @ValueSource(strings = {"경기도 이천시 부악로 40", "경기 이천시 부악로 40", "  경기도 광주시 농장  ", "경기도"})
    void explicitGyeonggiAddress(String address) {
        assertThat(matches(List.of("41"), null, null, address)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"광주 북구 농장", "광주시 농장", "이천시 부악로 40", "경기도로 10", "경기농장", "농장 경기도 이천시", "서울특별시 중구", "", "경기도/서울특별시 농장"})
    void ambiguousOrDifferentAddressIsNotGuessed(String address) {
        assertThat(matches(List.of("41"), null, null, address)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\t경기도 이천시", "\n경기도 이천시", "경기도\t이천시", "경기도\n이천시",
        "\u00a0경기도 이천시", "경기도\u00a0이천시", "\u3000경기도 이천시", "경기도\u3000이천시", "경기도\t"})
    void nonSpaceWhitespaceIsNotNormalizedIntoAnAddressBoundary(String address) {
        assertThat(matches(List.of("41"), null, null, address)).isFalse();
    }

    @Test
    void missingAddressIsNotMatched() {
        assertThat(matches(List.of("41"), null, null, null)).isFalse();
    }

    @Test
    void savedCodesTakePriorityEvenWhenAddressDisagrees() {
        assertThat(matches(List.of("41"), "41", "41500", "서울특별시 중구")).isTrue();
        assertThat(matches(List.of("41"), "11", "11110", "경기도 이천시")).isFalse();
        assertThat(matches(List.of("11"), "11", "11110", "경기도 이천시")).isTrue();
        // 불완전한 코드도 '모두 null인 기존 공고'로 간주하지 않는다.
        assertThat(matches(List.of("41"), "11", null, "경기도 이천시")).isFalse();
        assertThat(matches(List.of("41"), null, "11110", "경기도 이천시")).isFalse();
    }

    @Test
    void multipleProvincesAreOrAndDistrictSearchStillRequiresCode() {
        assertThat(matches(List.of("41", "11"), null, null, "서울특별시 중구")).isTrue();
        assertThat(matches(List.of("41", "11"), null, null, "경기 이천시")).isTrue();
        assertThat(matches(List.of("41", "11"), null, null, "부산광역시 동구")).isFalse();
        assertThat(matches(List.of("41500"), null, null, "경기도 이천시")).isFalse();
        assertThat(matches(List.of("41500"), "41", "41500", "다른 주소")).isTrue();
        assertThat(matches(List.of("41110"), "41", "41111", "다른 주소")).isTrue();
    }

    @Test
    void allCatalogProvinceNamesAreSupportedAndNoFilterStillIncludesUnspecified() {
        var provinces = SearchRegionCatalog.districts().stream()
            .collect(java.util.stream.Collectors.toMap(d -> d.provinceCode(), d -> d.provinceName(), (a, b) -> a));
        for (var row : provinces.entrySet()) {
            assertThat(matches(List.of(row.getKey()), null, null, row.getValue() + " 농장"))
                .as(row.getValue()).isTrue();
        }
        assertThat(matches(List.of(), null, null, "광주 농장")).isTrue();
    }

    @Test
    void explicitHistoricalNamesUseCurrentCatalogButBareGwangjuIsAmbiguous() {
        assertThat(matches(List.of("12"), null, null, "광주광역시 북구")).isTrue();
        assertThat(matches(List.of("12"), null, null, "전남 나주시")).isTrue();
        assertThat(matches(List.of("12"), null, null, "광주 북구")).isFalse();
        assertThat(matches(List.of("51"), null, null, "강원도 춘천시")).isTrue();
        assertThat(matches(List.of("52"), null, null, "전라북도 전주시")).isTrue();
    }

    @Test
    void addressFallbackDoesNotBypassOtherSearchConditions() {
        for (String crop : List.of("APPLE", "PEAR")) {
            var criteria = new Criteria(null, null, "경기도 이천시");
            var search = JobPostingSearch.parse(List.of("41"), List.of(crop),
                List.of("OPEN_FIELD_HARVEST"), null, null, null, null);
            assertThat(criteria.truth(search.candidates(null, LocalDateTime.parse("2026-12-05T00:00:00"))
                .toPredicate(criteria.root, criteria.query, criteria.builder))).isEqualTo(crop.equals("APPLE"));
        }
    }

    @Test
    void confirmedLegacyPostingBecomesVisibleInDistrictSearch() {
        var owner = new com.wonday.farm.member.Member("legacy", "hash", "고용주", com.wonday.farm.member.MemberRole.EMPLOYER);
        var posting = new JobPosting(owner, new com.wonday.farm.job.dto.CreateJobPostingRequest("제목", "설명", "C", null,
            "경기도 이천시 농장", new java.math.BigDecimal("37.1"), new java.math.BigDecimal("127.1"), "GMT+9", 2, 120000L, List.of(), "OPEN_FIELD_HARVEST"));
        assertThat(matches(List.of("41500"), posting.getProvinceCode(), posting.getDistrictCode(), posting.getWorkLocation())).isFalse();
        posting.confirmSearchRegion("41", "41500", LocalDateTime.parse("2026-12-06T00:00:00"));
        assertThat(matches(List.of("41500"), posting.getProvinceCode(), posting.getDistrictCode(), posting.getWorkLocation())).isTrue();
        assertThat(matches(List.of("41110"), posting.getProvinceCode(), posting.getDistrictCode(), posting.getWorkLocation())).isFalse();
    }

    private static boolean matches(List<String> regions, String province, String district, String address) {
        var criteria = new Criteria(province, district, address);
        var search = JobPostingSearch.parse(regions, null, null, null, null, null, null);
        return criteria.truth(search.candidates(null, LocalDateTime.parse("2026-12-05T00:00:00"))
            .toPredicate(criteria.root, criteria.query, criteria.builder));
    }

    // DB를 실행하지 않고 생성된 지역 조건을 행의 값으로 평가하는 단위 테스트 대역.
    // EXISTS는 true로 고정한다. 실제 SQL·DB 정렬 규칙·다른 모집 조건은 이 테스트 범위 밖이다.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final class Criteria {
        final Map<Expression<?>, Object> values = new IdentityHashMap<>();
        final Map<Predicate, Boolean> predicates = new IdentityHashMap<>();
        final Map<String, Path<?>> paths = new HashMap<>();
        final java.util.Set<Expression<?>> addresses = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        final java.util.Set<Expression<?>> binary = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        final Root<JobPosting> root;
        final CriteriaQuery<?> query = mock(CriteriaQuery.class);
        final CriteriaBuilder builder;

        Criteria(String province, String district, String address) {
            Map<String, Object> row = new HashMap<>();
            row.put("provinceCode", province); row.put("districtCode", district); row.put("workLocation", address);
            row.put("cropCode", "APPLE"); row.put("workGroupId", "OPEN_FIELD_HARVEST");
            root = mock(Root.class, call -> {
                if (!call.getMethod().getName().equals("get")) return org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
                String name = call.getArgument(0);
                return paths.computeIfAbsent(name, key -> {
                    Path<?> p = mock(Path.class, in -> {
                        if (!in.getMethod().getName().equals("in")) return org.mockito.Answers.RETURNS_DEFAULTS.answer(in);
                        Object value = row.get(key);
                        return predicate(value != null && ((java.util.Collection<?>) in.getArgument(0)).contains(value));
                    });
                    values.put(p, row.get(key)); return p;
                });
            });
            builder = mock(org.hibernate.query.criteria.HibernateCriteriaBuilder.class, call -> {
                Object[] args = call.getRawArguments();
                return switch (call.getMethod().getName()) {
                    case "trim" -> {
                        Expression<String> trimmed = mock(org.hibernate.query.criteria.JpaFunction.class);
                        Object value = values.get(args[0]);
                        // SQL TRIM 기본값처럼 U+0020 일반 공백만 양끝에서 제거한다.
                        values.put(trimmed, value == null ? null : value.toString().replaceAll("^ +| +$", ""));
                        addresses.add(trimmed);
                        yield trimmed;
                    }
                    case "collate" -> {
                        assertThat(args[1]).isEqualTo("utf8mb4_0900_bin");
                        Expression<String> collated = mock(org.hibernate.query.criteria.JpaFunction.class);
                        values.put(collated, values.get(args[0])); addresses.add(collated); binary.add(collated);
                        yield collated;
                    }
                    case "equal" -> {
                        requireBinaryAddress(args[0]);
                        yield predicate(Objects.equals(values.get(args[0]), args[1]));
                    }
                    case "isNull" -> predicate(values.get(args[0]) == null);
                    case "like" -> {
                        requireBinaryAddress(args[0]);
                        String value = (String) values.get(args[0]);
                        String pattern = (String) args[1];
                        yield predicate(value != null && value.startsWith(pattern.substring(0, pattern.length() - 1)));
                    }
                    case "or", "and" -> {
                        Object[] terms = args.length == 1 && args[0] instanceof Predicate[] ps ? ps : args;
                        boolean conjunction = call.getMethod().getName().equals("and");
                        yield predicate(conjunction ? Arrays.stream(terms).allMatch(p -> truth((Predicate) p))
                            : Arrays.stream(terms).anyMatch(p -> truth((Predicate) p)));
                    }
                    case "exists" -> predicate(true);
                    case "disjunction" -> predicate(false);
                    default -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
                };
            });
            Subquery<Long> sub = mock(Subquery.class);
            Root<WorkSchedule> schedule = mock(Root.class);
            org.mockito.Mockito.when(query.subquery(Long.class)).thenReturn(sub);
            org.mockito.Mockito.when(sub.from(WorkSchedule.class)).thenReturn(schedule);
            org.mockito.Mockito.when(sub.select(org.mockito.ArgumentMatchers.any())).thenReturn(sub);
        }

        void requireBinaryAddress(Object expression) {
            if (addresses.contains(expression) && !binary.contains(expression))
                throw new AssertionError("주소 비교에는 바이너리 정렬 규칙이 필요함");
        }

        Predicate predicate(boolean value) {
            Predicate result = mock(org.hibernate.query.criteria.JpaPredicate.class); predicates.put(result, value); return result;
        }
        boolean truth(Predicate predicate) {
            if (!predicates.containsKey(predicate)) throw new AssertionError("평가하지 않은 조건");
            return predicates.get(predicate);
        }
    }
}
