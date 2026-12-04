package com.wonday.farm.work.repository;

import static org.assertj.core.api.Assertions.assertThat;
import com.wonday.farm.testsupport.MySqlTestDatabase;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

// 실행은 별도 승인된 통합 검증에서만 한다. 실제 저장소의 SQL을 MySQL에서 실행한다.
@Tag("integration")
class PostingApplicantGroupPagingIntegrationTest {
    @Test void reapplicationBetweenPagesKeepsFirstPostingWorkerAnchor() throws Exception {
        String schema = "group_paging_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection c = MySqlTestDatabase.rootConnection(""); var sql = c.createStatement()) {
            sql.executeUpdate("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4");
        }
        try {
            Flyway.configure().dataSource(MySqlTestDatabase.rootJdbcUrl(schema), "root", MySqlTestDatabase.rootPassword())
                .locations("classpath:db/migration").load().migrate();
            try (Connection c = MySqlTestDatabase.rootConnection(schema); var sql = c.createStatement()) {
                sql.executeUpdate("INSERT INTO member (id,login_id,password_hash,name,role) VALUES (1,'e','h','고용주','EMPLOYER'),(2,'a','h','A','WORKER'),(3,'b','h','B','WORKER'),(4,'c','h','C','WORKER')");
                sql.executeUpdate("INSERT INTO job_posting (id,employer_id,title,description,crop_code,work_type_code,work_location,default_headcount,default_daily_wage) VALUES (1,1,'t','d','C',NULL,'L',3,100000)");
                sql.executeUpdate("INSERT INTO work_schedule (id,job_posting_id,work_date,planned_start_at,planned_end_at,status) VALUES (1,1,'2026-12-20','2026-12-20 08:00:00','2026-12-20 17:00:00','OPEN')");
                sql.executeUpdate("INSERT INTO application (id,work_schedule_id,worker_id,status) VALUES (10,1,2,'NOT_SELECTED'),(29,1,3,'PENDING'),(30,1,4,'PENDING')");
                assertThat(groups(c, 0, 2, "ALL")).containsExactly(10L,29L);
                // 재지원의 영속 상태: 이전 회차는 남기고 현재 회차만 새 ID로 교체한다.
                sql.executeUpdate("UPDATE application SET is_current=0 WHERE id=10");
                sql.executeUpdate("INSERT INTO application (id,work_schedule_id,worker_id,status,application_round,is_current) VALUES (40,1,2,'PENDING',2,1)");
                assertThat(groups(c, 29, 2, "ALL")).containsExactly(30L);
                assertThat(groups(c, 0, 10, "ALL")).containsExactly(10L,29L,30L);
                assertThat(groups(c, 0, 10, "NOT_SELECTED")).isEmpty();
                assertThat(groups(c, 0, 10, "PENDING")).containsExactly(10L,29L,30L);
            }
        } finally {
            try (Connection c = MySqlTestDatabase.rootConnection(""); var sql = c.createStatement()) {
                sql.executeUpdate("DROP DATABASE " + schema);
            }
        }
    }
    private static List<Long> groups(Connection c, long after, int limit, String filter) throws Exception {
        String query = PostingApplicantGroupRepository.class.getMethod("groups",long.class,long.class,String.class,long.class,int.class)
            .getAnnotation(Query.class).value().replace(":postingId","1").replace(":employerId","1")
            .replace(":afterId",Long.toString(after)).replace(":fetchLimit",Integer.toString(limit)).replace(":filter","'"+filter+"'");
        List<Long> anchors = new ArrayList<>();
        try (var sql = c.createStatement(); var rs = sql.executeQuery(query)) {
            while (rs.next()) anchors.add(rs.getLong("anchorId"));
        }
        return anchors;
    }
}
