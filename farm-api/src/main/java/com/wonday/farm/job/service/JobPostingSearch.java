package com.wonday.farm.job.service;

import java.time.*;
import java.util.*;
import jakarta.persistence.criteria.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import com.wonday.farm.job.entity.*;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import com.wonday.farm.job.validation.WorkGroupValidator;
import com.wonday.farm.reference.SearchRegionCatalog;

public record JobPostingSearch(Set<String> regions, Set<String> cropCodes, Set<String> workGroupIds,
        Set<LocalDate> dates, LocalTime startTime, LocalTime endTime, List<String> words) {
    public static final int MAX_SEARCH_TARGET_BYTES = 4096;
    private static final String SEARCH_TARGET_PREFIX = "/api/farm/job-postings?page=2147483647&size=100";
    public static void validateRequestTarget(String uri, String query) {
        var target = uri + (query == null || query.isEmpty() ? "" : "?" + query);
        if (target.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_SEARCH_TARGET_BYTES) throw tooLarge();
    }
    private static WorkerJobPostingException tooLarge() {
        return bad("search", "검색 조건이 너무 많습니다. 날짜·지역·품목 선택을 줄여 주세요. 인코딩된 검색 주소는 4096바이트까지 지원합니다.");
    }
    private void validateEncodedSize() {
        var target = new StringBuilder(SEARCH_TARGET_PREFIX);
        for (var entry : Map.of("regions", regions, "cropCodes", cropCodes, "workGroupIds", workGroupIds).entrySet())
            for (var value : entry.getValue()) append(target, entry.getKey(), value);
        for (var day : dates) append(target, "dates", day.toString());
        if (startTime != null) append(target, "startTime", startTime.toString());
        if (endTime != null) append(target, "endTime", endTime.toString());
        if (!words.isEmpty()) append(target, "q", String.join(" ", words));
        if (target.length() > MAX_SEARCH_TARGET_BYTES) throw tooLarge();
    }
    private static void append(StringBuilder target, String name, String value) {
        target.append('&').append(name).append('=').append(java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8));
    }
    public static JobPostingSearch empty() { return parse(null, null, null, null, null, null, null); }
    public static JobPostingSearch parse(List<String> regions, List<String> crops, List<String> groups,
            List<String> dates, String start, String end, String query) {
        var rs = strings(regions, 100, "regions"); var cs = strings(crops, 100, "cropCodes");
        var gs = strings(groups, 6, "workGroupIds"); var ds = strings(dates, 366, "dates");
        if (rs.stream().anyMatch(c -> !SearchRegionCatalog.known(c))) throw bad("regions", "지역 코드를 확인해 주세요.");
        var normalized = new LinkedHashSet<>(rs);
        normalized.removeIf(c -> c.length() == 5 && rs.contains(c.substring(0, 2)));
        if (cs.stream().anyMatch(c -> !c.matches("[A-Za-z0-9]{1,40}"))) throw bad("cropCodes", "품목 코드를 확인해 주세요.");
        if (gs.stream().anyMatch(c -> !c.matches(WorkGroupValidator.PATTERN))) throw bad("workGroupIds", "작업군을 확인해 주세요.");
        var days = new LinkedHashSet<LocalDate>();
        for (var d : ds) {
            try { if (!d.matches("\\d{4}-\\d{2}-\\d{2}") || d.startsWith("0000")) throw new DateTimeException("format"); days.add(LocalDate.parse(d)); }
            catch (DateTimeException ex) { throw bad("dates", "근무일 형식을 확인해 주세요."); }
        }
        var a = time(start, "startTime"); var b = time(end, "endTime");
        if (a != null && b != null && !a.isBefore(b)) throw bad("startTime", "시작 시간은 종료 시간보다 빨라야 합니다.");
        var unique = new LinkedHashSet<String>();
        if (query != null) for (var word : query.toLowerCase(Locale.ROOT).split("(?U)[\\s\\p{Z}\\uFEFF]+"))
            if (!word.isBlank()) unique.add(word);
        var text = String.join(" ", unique);
        if (unique.size() > 10 || text.codePointCount(0, text.length()) > 100)
            throw bad("q", "공백 정리·중복 제거 후 검색어는 100자·10단어 이내여야 합니다.");
        var result = new JobPostingSearch(Set.copyOf(normalized), cs, gs, Set.copyOf(days), a, b, List.copyOf(unique));
        result.validateEncodedSize();
        return result;
    }
    public boolean active() { return !regions.isEmpty() || !cropCodes.isEmpty() || !workGroupIds.isEmpty() ||
        !dates.isEmpty() || startTime != null || endTime != null || !words.isEmpty(); }
    public boolean matches(WorkSchedule s) {
        if (!dates.isEmpty() && !dates.contains(s.getWorkDate())) return false;
        // 날짜와 시간은 같은 일정에서 충족한다. 종료 경계는 근무일 당일이므로 익일 종료를 오인하지 않는다.
        if (startTime != null && (s.getPlannedStartAt() == null || s.getPlannedStartAt().isBefore(s.getWorkDate().atTime(startTime)))) return false;
        return endTime == null || s.getPlannedEndAt() != null && !s.getPlannedEndAt().isAfter(s.getWorkDate().atTime(endTime));
    }
    public Specification<JobPosting> candidates(Long beforeId, LocalDateTime earliestStart) {
        return (root, query, cb) -> {
            var all = new ArrayList<Predicate>();
            if (beforeId != null) all.add(cb.lessThan(root.get("id"), beforeId));
            if (!cropCodes.isEmpty()) all.add(root.get("cropCode").in(cropCodes));
            if (!workGroupIds.isEmpty()) all.add(root.get("workGroupId").in(workGroupIds));
            if (!regions.isEmpty()) {
                var any = new ArrayList<Predicate>();
                for (var r : regions) any.add(r.length() == 2 ? cb.or(cb.equal(root.get("provinceCode"), r),
                        LegacySearchRegion.matches(root, cb, r))
                    : root.get("districtCode").in(SearchRegionCatalog.coveredDistricts(r)));
                all.add(cb.or(any.toArray(Predicate[]::new)));
            }
            for (var word : words) all.add(cb.or(
                cb.greaterThan(cb.locate(cb.lower(root.get("title")), word), 0),
                cb.greaterThan(cb.locate(cb.lower(root.get("description")), word), 0),
                cb.greaterThan(cb.locate(cb.lower(root.get("workLocation")), word), 0)));
            var sub = query.subquery(Long.class); var schedule = sub.from(WorkSchedule.class);
            var conditions = new ArrayList<Predicate>();
            conditions.add(cb.equal(schedule.get("jobPosting"), root));
            conditions.add(cb.equal(schedule.get("status"), WorkSchedule.Status.OPEN));
            conditions.add(cb.greaterThan(schedule.get("plannedStartAt"), earliestStart));
            if (!dates.isEmpty()) conditions.add(schedule.get("workDate").in(dates));
            sub.select(schedule.get("id")).where(conditions.toArray(Predicate[]::new));
            all.add(cb.exists(sub));
            return cb.and(all.toArray(Predicate[]::new));
        };
    }
    private static LocalTime time(String value, String field) {
        if (value == null || value.isEmpty()) return null;
        try { if (!value.matches("\\d{2}:\\d{2}")) throw new DateTimeException("format"); return LocalTime.parse(value); }
        catch (DateTimeException ex) { throw bad(field, "시간은 HH:mm 형식이어야 합니다."); }
    }
    private static Set<String> strings(List<String> values, int max, String field) {
        if (values == null) return Set.of();
        if (values.size() > max || values.stream().anyMatch(v -> v == null || v.isBlank()))
            throw bad(field, "검색 조건의 개수와 값을 확인해 주세요.");
        return Set.copyOf(values);
    }
    private static WorkerJobPostingException bad(String field, String message) {
        return new WorkerJobPostingException(HttpStatus.BAD_REQUEST, "INVALID_SEARCH", message, field);
    }
}
