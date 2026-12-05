package com.wonday.farm.job.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.reference.SearchRegionCatalog;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;

// 기존 공고의 검색 보조 조건일 뿐 주소에서 지역 코드를 저장하거나 시군구를 추정하지 않는다.
final class LegacySearchRegion {
    private LegacySearchRegion() {}

    // 현재 저장소 카탈로그의 시도 코드에 대응하는 명확한 주소 표기만 허용한다.
    // '광주'는 경기도 광주시와 구분할 수 없어 허용하지 않는다.
    private static final Map<String, List<String>> ALIASES = Map.ofEntries(
        Map.entry("11", List.of("서울")),
        Map.entry("12", List.of("전라남도", "전남", "광주광역시")),
        Map.entry("26", List.of("부산")), Map.entry("27", List.of("대구")),
        Map.entry("28", List.of("인천")), Map.entry("30", List.of("대전")),
        Map.entry("31", List.of("울산")), Map.entry("36", List.of("세종")),
        Map.entry("41", List.of("경기")), Map.entry("43", List.of("충북")),
        Map.entry("44", List.of("충남")), Map.entry("47", List.of("경북")),
        Map.entry("48", List.of("경남")), Map.entry("50", List.of("제주도", "제주")),
        Map.entry("51", List.of("강원도", "강원")),
        Map.entry("52", List.of("전라북도", "전북"))
    );

    static Predicate matches(Root<JobPosting> root, CriteriaBuilder cb, String provinceCode) {
        var names = new LinkedHashSet<String>();
        for (var district : SearchRegionCatalog.districts()) {
            if (district.provinceCode().equals(provinceCode)) names.add(district.provinceName());
        }
        // 카탈로그에서 사라진 코드를 별칭만으로 되살리지 않는다.
        if (names.isEmpty()) return cb.disjunction();
        names.addAll(ALIASES.getOrDefault(provinceCode, List.of()));
        // MySQL 기본 ai_ci 정렬 규칙은 NBSP·전각 공백을 U+0020과 같게 볼 수 있다.
        // 동등 비교와 LIKE 모두 같은 바이너리 정렬 규칙을 사용한다.
        var address = ((HibernateCriteriaBuilder) cb).collate(
            cb.trim(root.<String>get("workLocation")), "utf8mb4_0900_bin");
        var addresses = new ArrayList<Predicate>();
        for (var name : names) {
            // 첫 주소 단어의 경계까지 검사한다. '경기도로', '서울농장', 중간 등장 등은 제외한다.
            addresses.add(cb.equal(address, name));
            addresses.add(cb.like(address, name + " %"));
        }
        return cb.and(cb.isNull(root.get("provinceCode")), cb.isNull(root.get("districtCode")),
            cb.or(addresses.toArray(Predicate[]::new)));
    }
}
