package com.wonday.farm.job.service;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.time.LocalDate;
import java.time.LocalDateTime;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.reference.SearchRegionCatalog;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class JobPostingSearchPolicyTest {
    private JobPostingSearch search(List<String> dates, String a, String b, String q) {
        return JobPostingSearch.parse(null, null, null, dates, a, b, q);
    }
    @Test void normalizesWordsBeforeLimits() {
        assertThat(search(null, null, null, "  APPLE apple \n 수확  ").words()).containsExactly("apple", "수확");
        assertThat(search(null, null, null, "😀".repeat(100)).words()).hasSize(1);
        assertThatThrownBy(() -> search(null, null, null, "😀".repeat(101))).hasMessageContaining("100자");
        assertThatThrownBy(() -> search(null, null, null, "a b c d e f g h i j k")).hasMessageContaining("10단어");
    }
    @Test void provinceAllDominatesDistrictAndCityContainsItsWards() {
        var value = JobPostingSearch.parse(List.of("41", "41500"), null, null, null, null, null, null);
        assertThat(value.regions()).containsExactly("41");
        assertThat(SearchRegionCatalog.coveredDistricts("41110")).contains("41111");
        assertThatThrownBy(() -> SearchRegionCatalog.require("11", "41500")).isInstanceOf(RuntimeException.class);
    }
    @Test void rejectsInvalidTimeRanges() {
        assertThatThrownBy(() -> search(null, "09:00", "09:00", null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> search(null, "17:00", "09:00", null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> search(null, "24:00", null, null)).isInstanceOf(RuntimeException.class);
    }
    @Test void datesAndTimeMustMatchSameScheduleAndEndBoundaryRetainsDate() {
        var row = mock(WorkSchedule.class);
        when(row.getWorkDate()).thenReturn(LocalDate.parse("2026-12-20"));
        when(row.getPlannedStartAt()).thenReturn(LocalDateTime.parse("2026-12-20T09:00"));
        when(row.getPlannedEndAt()).thenReturn(LocalDateTime.parse("2026-12-21T16:00"));
        assertThat(search(List.of("2026-12-20", "2026-12-22"), "09:00", "17:00", null).matches(row)).isFalse();
        assertThat(search(List.of("2026-12-20"), "09:00", null, null).matches(row)).isTrue();
        assertThat(search(List.of("2026-12-21"), null, null, null).matches(row)).isFalse();
    }
}
