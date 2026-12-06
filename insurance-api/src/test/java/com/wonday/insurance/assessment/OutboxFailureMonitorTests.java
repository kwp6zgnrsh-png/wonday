package com.wonday.insurance.assessment;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties={"insurance.assessment.enabled=false","insurance.farm.polling.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class OutboxFailureMonitorTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @Autowired WeatherAssessmentOutboxRepository outbox;

    @Test void failureAfterKoreanMidnightUsesFailureDateAndLatestAttemptTimeNotCreationDate() throws Exception {
        var fixture=new WeatherAssessmentRecoveryFixtures(jdbc,json).create();
        var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(fixture.adminLogin(), WeatherAssessmentRecoveryFixtures.PASSWORD)))
            .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        var created=LocalDateTime.parse("2026-12-02T14:59:50"); // GMT+9 23:59:50
        var failed=LocalDateTime.parse("2026-12-02T15:00:05");  // GMT+9 following day 00:00:05
        long job=insert("insert into ai_analysis_job(claim_case_id,model_version,status,requested_at) values (?,'monitor-test','REQUESTED',?)",fixture.claimId(),created);
        String type=WeatherAssessmentMessaging.REQUEST_TYPE;
        long id=insert("insert into outbox_event(event_ref,job_id,event_type,payload_json,publish_status,attempt_count,next_attempt_at,created_at) values (?,?,?,'{}','PENDING',0,?,?)",UUID.randomUUID().toString(),job,type,created,created);
        String lease=UUID.randomUUID().toString();
        assertThat(outbox.tryClaim(id,type,lease,created.plusSeconds(1),failed.plusMinutes(5))).isEqualTo(1);
        assertThat(outbox.markRetryable(id,type,lease,failed,failed.plusMinutes(1),"BROKER_UNAVAILABLE")).isEqualTo(1);
        assertThat(outbox.findById(id).orElseThrow().getLastFailedAt()).isEqualTo(failed);
        String path="/api/admin/activity-logs/monitor";
        mvc.perform(get(path).session(session).param("date","2026-12-02").param("q","발행"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.counts.total").value(0)).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(path).session(session).param("date","2026-12-03").param("q","발행").param("level","ERROR"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.counts.error").value(1)).andExpect(jsonPath("$.buckets[0].error").value(1))
            .andExpect(jsonPath("$.items[0].id").value("6:"+id)).andExpect(jsonPath("$.items[0].occurredAt").value("2026-12-03T00:00:05+09:00"));
        // A stale/foreign lease must not change the timestamp. A later real retry advances it.
        assertThat(outbox.markRetryable(id,type,"wrong-lease",failed.plusSeconds(1),failed.plusMinutes(2),"WRONG_LEASE")).isZero();
        assertThat(outbox.findById(id).orElseThrow().getLastFailedAt()).isEqualTo(failed);
        var later=failed.plusMinutes(2);String second=UUID.randomUUID().toString();
        assertThat(outbox.tryClaim(id,type,second,later.minusSeconds(1),later.plusMinutes(5))).isEqualTo(1);
        assertThat(outbox.markRetryable(id,type,second,later,later.plusMinutes(1),"BROKER_UNAVAILABLE")).isEqualTo(1);
        mvc.perform(get(path).session(session).param("date","2026-12-03").param("q","발행"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].occurredAt").value("2026-12-03T00:02:05+09:00"));
        String third=UUID.randomUUID().toString();var published=later.plusMinutes(2);
        assertThat(outbox.tryClaim(id,type,third,published.minusSeconds(1),published.plusMinutes(5))).isEqualTo(1);
        assertThat(outbox.markPublished(id,type,third,published)).isEqualTo(1);
        assertThat(outbox.findById(id).orElseThrow().getLastFailedAt()).isEqualTo(later);
        mvc.perform(get(path).session(session).param("date","2026-12-03").param("q","발행"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.counts.error").value(0)).andExpect(jsonPath("$.items[0].level").value("INFO"))
            .andExpect(jsonPath("$.items[0].occurredAt").value("2026-12-03T00:04:05+09:00"));
    }
    private long insert(String sql,Object...values){
        var keys=new GeneratedKeyHolder();jdbc.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<values.length;i++)s.setObject(i+1,values[i]);return s;},keys);return keys.getKey().longValue();
    }
}
