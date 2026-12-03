package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.*;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import org.junit.jupiter.api.Test;

class JobPostingSearchSizeTest {
    private static final String PREFIX = "/api/farm/job-postings?page=2147483647&size=100";
    private static List<String> dates(int count) {
        return IntStream.range(0, count).mapToObj(i -> LocalDate.of(2026, 1, 1).plusDays(i).toString()).toList();
    }
    @Test void maximumCombinationIsRejectedBeforeQuery() {
        var crops = IntStream.range(0, 100).mapToObj(i -> "C" + i).toList();
        assertThatThrownBy(() -> JobPostingSearch.parse(null, crops, null, dates(366), null, null, null))
            .isInstanceOfSatisfying(WorkerJobPostingException.class, e -> {
                assertThat(e.code()).isEqualTo("INVALID_SEARCH"); assertThat(e.field()).isEqualTo("search");
            });
    }
    @Test void encodedBoundaryAndOneByteOverflow() {
        int count = (4096 - PREFIX.length() - 4) / 17;
        int words = 4096 - PREFIX.length() - count * 17 - 3;
        assertThatCode(() -> JobPostingSearch.parse(null, null, null, dates(count), null, null, "a".repeat(words))).doesNotThrowAnyException();
        assertThatThrownBy(() -> JobPostingSearch.parse(null, null, null, dates(count), null, null, "a".repeat(words + 1)))
            .isInstanceOf(WorkerJobPostingException.class);
    }
    @Test void countsPercentEncodedUtf8RatherThanCharacters() {
        assertThatThrownBy(() -> JobPostingSearch.parse(null, null, null, dates(200), null, null, "가".repeat(80)))
            .isInstanceOf(WorkerJobPostingException.class);
        assertThatCode(() -> JobPostingSearch.parse(null, null, null, dates(100), null, null, "가".repeat(80))).doesNotThrowAnyException();
    }
    @Test void rawTargetBoundaryIncludesPathAndQuery() {
        String uri = "/api/job-postings", query = "q=" + "a".repeat(4096-uri.length()-3);
        assertThatCode(() -> JobPostingSearch.validateRequestTarget(uri, query)).doesNotThrowAnyException();
        assertThatThrownBy(() -> JobPostingSearch.validateRequestTarget(uri, query + "a")).isInstanceOf(WorkerJobPostingException.class);
    }

    // PR #126 P2 재검증 보강(검증자 작성, 2026-12-03).
    private static WorkerJobPostingException rejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        return (WorkerJobPostingException) catchThrowableOfType(WorkerJobPostingException.class, call);
    }
    @Test void specialCharactersUseTheSameEncodedLengthAsTheBrowser() {
        String raw = "~*-._!'()+&%=#/?", encoded = "%7E*-._%21%27%28%29%2B%26%25%3D%23%2F%3F";
        int count = 200, rest = 4096 - PREFIX.length() - count * 17 - 3 - encoded.length();
        while (rest > 80) { count++; rest -= 17; }
        String fill = "a".repeat(rest); int days = count;
        assertThatCode(() -> JobPostingSearch.parse(null, null, null, dates(days), null, null, raw + fill)).doesNotThrowAnyException();
        assertThat(rejected(() -> JobPostingSearch.parse(null, null, null, dates(days), null, null, raw + fill + "a")).field()).isEqualTo("search");
    }
    @Test void koreanBoundaryCountsNineBytesPerCharacterAndSpaceOne() {
        int count = 220, rest = 4096 - PREFIX.length() - count * 17 - 3 - 10; // "가" + 공백
        String tail = "가 " + "a".repeat(rest - 0);
        int days = count + Math.max(0, (rest - 90 + 16) / 17); String text = "가 " + "a".repeat(rest - (days - count) * 17);
        assertThat(tail).isNotEmpty();
        assertThatCode(() -> JobPostingSearch.parse(null, null, null, dates(days), null, null, text)).doesNotThrowAnyException();
        assertThat(rejected(() -> JobPostingSearch.parse(null, null, null, dates(days), null, null, text + "a")).code()).isEqualTo("INVALID_SEARCH");
    }
    @Test void sizeIsMeasuredAfterDeduplicationAndCoversEveryCondition() {
        var twice = new java.util.ArrayList<>(dates(180)); twice.addAll(dates(180));
        assertThatCode(() -> JobPostingSearch.parse(null, null, null, twice, null, null, "사과 ".repeat(200))).doesNotThrowAnyException();
        int count = (4096 - PREFIX.length()) / 17; // 남은 자리 17바이트 미만: 어떤 조건이든 하나 더하면 넘는다
        assertThatCode(() -> JobPostingSearch.parse(null, null, null, dates(count), null, null, null)).doesNotThrowAnyException();
        for (var call : List.<org.assertj.core.api.ThrowableAssert.ThrowingCallable>of(
            () -> JobPostingSearch.parse(null, List.of("C".repeat(40)), null, dates(count), null, null, null),
            () -> JobPostingSearch.parse(null, null, List.of("OPEN_FIELD_HARVEST"), dates(count), null, null, null),
            () -> JobPostingSearch.parse(null, null, null, dates(count), "09:00", "18:00", null),
            () -> JobPostingSearch.parse(List.of("11", "41"), null, null, dates(count), null, null, null)))
            assertThat(rejected(call).field()).isEqualTo("search");
    }
    @Test void individualLimitsStillApplyFirst() {
        assertThat(rejected(() -> JobPostingSearch.parse(null, null, null, dates(367), null, null, null)).field()).isEqualTo("dates");
        assertThat(rejected(() -> JobPostingSearch.parse(null, java.util.Collections.nCopies(101, "A"), null, null, null, null, null)).field()).isEqualTo("cropCodes");
    }
    @Test void rawTargetAllowsMissingQueryAndCountsUtf8Bytes() {
        assertThatCode(() -> JobPostingSearch.validateRequestTarget("/api/job-postings", null)).doesNotThrowAnyException();
        assertThatCode(() -> JobPostingSearch.validateRequestTarget("/api/job-postings", "")).doesNotThrowAnyException();
        assertThat(rejected(() -> JobPostingSearch.validateRequestTarget("/api/job-postings", "q=" + "가".repeat(1400))).field()).isEqualTo("search");
    }
}
