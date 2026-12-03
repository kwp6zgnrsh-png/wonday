package com.wonday.farm.reference;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import com.wonday.farm.job.exception.JobPostingException;

// 행정표준코드 공식 현존 법정동 자료(2026-12-03 수집)의 시도 2자리/시군구 5자리.
public final class SearchRegionCatalog {
    public record District(String provinceCode, String code, String provinceName, String name) {}
    private static final List<District> ALL = load();
    private SearchRegionCatalog() {}
    public static List<District> districts() { return ALL; }
    public static boolean known(String code) {
        return code != null && (code.matches("\\d{2}") ? ALL.stream().anyMatch(d -> d.provinceCode().equals(code))
            : ALL.stream().anyMatch(d -> d.code().equals(code)));
    }
    public static void require(String province, String district) {
        if (province == null || district == null || ALL.stream().noneMatch(d -> d.provinceCode().equals(province) && d.code().equals(district)))
            throw new JobPostingException("INVALID_SEARCH_REGION", "목록에서 시·도와 시·군·구를 함께 확인해 주세요.", "districtCode");
    }
    // 일반시 전체(예: 수원시) 선택은 해당 일반구까지 포함한다. 이름은 공식 목록에서만 사용한다.
    public static Set<String> coveredDistricts(String selected) {
        var parent = ALL.stream().filter(d -> d.code().equals(selected)).findFirst().orElseThrow();
        var result = new LinkedHashSet<String>();
        for (var d : ALL) if (d.provinceCode().equals(parent.provinceCode()) &&
            (d.code().equals(selected) || d.name().startsWith(parent.name() + " "))) result.add(d.code());
        return Set.copyOf(result);
    }
    private static List<District> load() {
        try (var in = new ClassPathResource("reference/search-regions.csv").getInputStream();
             var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            var rows = new ArrayList<District>(); var seen = new HashSet<String>();
            reader.readLine();
            for (String line; (line = reader.readLine()) != null;) {
                if (line.isBlank()) continue;
                var c = line.split(",", -1);
                if (c.length != 4 || !c[0].matches("\\d{2}") || !c[1].matches("\\d{5}") ||
                    !c[1].startsWith(c[0]) || c[2].isBlank() || c[3].isBlank() || !seen.add(c[1]))
                    throw new IllegalStateException("Invalid search region catalog");
                rows.add(new District(c[0], c[1], c[2], c[3]));
            }
            return List.copyOf(rows);
        } catch (IOException error) { throw new IllegalStateException("Cannot read official search regions", error); }
    }
}
