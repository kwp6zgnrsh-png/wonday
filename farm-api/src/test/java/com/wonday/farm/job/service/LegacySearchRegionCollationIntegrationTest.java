package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.assertThat;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.testsupport.MySqlTestDatabase;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

// 별도로 승인된 MySQL 8.4 통합 검증에서만 실행한다. 단위 테스트 실행에서는 제외된다.
@Tag("integration")
@SpringBootTest
@Import(MySqlTestDatabase.class)
@Transactional
class LegacySearchRegionCollationIntegrationTest {
    @PersistenceContext EntityManager entityManager;

    @Test
    void binaryAddressComparisonRejectsNbspAndIdeographicSpaceForListAndCalendarCandidates() {
        assertThat(MySqlTestDatabase.IMAGE).isEqualTo("mysql:8.4");
        assertThat(entityManager.createNativeQuery("SELECT COLLATION_NAME FROM information_schema.COLUMNS "
            + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='job_posting' AND COLUMN_NAME='work_location'", String.class)
            .getSingleResult()).isEqualTo("utf8mb4_0900_ai_ci");
        Member employer = new Member("region-" + UUID.randomUUID(), "hash", "지역 검증", MemberRole.EMPLOYER);
        entityManager.persist(employer);
        List<Long> included = new java.util.ArrayList<>();
        for (String address : List.of("경기도 이천시", "경기 이천시", "  경기도 이천시  ", "경기도",
                "경기도\u00a0이천시", "경기도\u3000이천시", "경기도\u00a0", "경기도\u3000",
                "\u00a0경기도 이천시", "\u3000경기도 이천시", "광주 북구")) {
            JobPosting posting = new JobPosting(employer, new CreateJobPostingRequest("지역 검증", "설명",
                "VC02100100100102", null, address, new BigDecimal("37.1"), new BigDecimal("127.1"),
                "GMT+9", 2, 120000L, List.of(), "OPEN_FIELD_HARVEST"));
            entityManager.persist(posting);
            WorkSchedule schedule = new WorkSchedule(posting, new CreateJobPostingRequest.Schedule(
                LocalDate.parse("2030-01-10"), LocalDateTime.parse("2030-01-10T09:00:00"),
                LocalDateTime.parse("2030-01-10T18:00:00"), null, null));
            entityManager.persist(schedule);
            if (included.size() < 4) included.add(posting.getId());
        }
        entityManager.flush();
        for (List<String> days : List.of(List.<String>of(), List.of("2030-01-10", "2030-01-11"))) {
            var cb = entityManager.getCriteriaBuilder();
            var query = cb.createQuery(Long.class);
            var root = query.from(JobPosting.class);
            var search = JobPostingSearch.parse(List.of("41"), null, null, days, null, null, null);
            query.select(root.get("id")).where(cb.and(
                cb.equal(root.get("employer"), employer),
                search.candidates(null, LocalDateTime.parse("2026-12-05T00:00:00")).toPredicate(root, query, cb)))
                .orderBy(cb.asc(root.get("id")));
            assertThat(entityManager.createQuery(query).getResultList()).containsExactlyElementsOf(included);
        }
    }
}
