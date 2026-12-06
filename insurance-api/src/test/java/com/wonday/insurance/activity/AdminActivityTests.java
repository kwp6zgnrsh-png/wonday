package com.wonday.insurance.activity;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.jayway.jsonpath.JsonPath;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties="insurance.admin-public.enabled=true")
@AutoConfigureMockMvc
@Transactional
class AdminActivityTests {
    static final String PATH="/api/admin/activity-logs";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired com.wonday.insurance.member.WeatherBatchAccountService batchActor;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired com.wonday.insurance.member.MemberAccessService memberAccess;
    Account admin,worker;
    record Account(long id,MockHttpSession session) {}
    @BeforeEach void setup() throws Exception { admin=account("ADMIN"); worker=account("WORKER"); }

    @Test void persistedRejectionIsVisibleToAnotherAdminAndReloadWithoutBrowserState() throws Exception {
        long claim=claim();
        String updatedAt=jdbc.queryForObject("select updated_at from claim_case where id=?",java.time.LocalDateTime.class,claim).atOffset(java.time.ZoneOffset.UTC).toString();
        mvc.perform(post("/api/admin/claims/"+claim+"/reject").session(admin.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"취소 확인서 보완 필요\",\"expectedUpdatedAt\":\""+updatedAt+"\"}")).andExpect(status().isNoContent());
        var other=account("ADMIN"); long before=jdbc.queryForObject("select count(*) from claim_history",Long.class);
        for(var account:List.of(admin,other)) mvc.perform(get(PATH).session(account.session()).param("scope","CLAIM").param("targetId",String.valueOf(claim)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.items[0].action").value("REJECT")).andExpect(jsonPath("$.items[0].actorId").value(admin.id()))
            .andExpect(jsonPath("$.items[0].fromStatus").value("REVIEWING")).andExpect(jsonPath("$.items[0].toStatus").value("REJECTED"))
            .andExpect(jsonPath("$.items[0].reason").value("취소 확인서 보완 필요"));
        assertThat(jdbc.queryForObject("select count(*) from claim_history",Long.class)).isEqualTo(before);
    }
    @Test void keysetPaginationDoesNotSkipSameTimestampOrCollidingSourceIds() throws Exception {
        long claim=claim();
        for(int i=0;i<3;i++)insert("insert into claim_history(claim_case_id,actor_id,action,to_status,reason,created_at) values (?,?,'REJECT','REJECTED',?,'2026-12-02 15:00:00.123456')",claim,admin.id(),"반려 "+i);
        weather("2026-12-02 15:00:00.123456");
        String cursor=null;var ids=new java.util.HashSet<String>();
        do {
            var request=get(PATH).session(admin.session()).param("limit","1"); if(cursor!=null)request.param("cursor",cursor);
            String body=mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            List<String> rows=JsonPath.read(body,"$.items[*].id");rows.forEach(id->assertThat(ids.add(id)).isTrue());
            cursor=JsonPath.read(body,"$.nextCursor");
        }while(cursor!=null);
        assertThat(ids).hasSize(4);
    }
    @Test void gmt9DateFiltersIncludeMidnightAndWeatherFailuresWithActor() throws Exception {
        weather("2026-12-02 15:00:00.000000");
        mvc.perform(get(PATH).session(admin.session()).param("scope","WEATHER").param("fromDate","2026-12-03").param("toDate","2026-12-03").param("actorId",String.valueOf(admin.id())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].occurredAt").value("2026-12-03T00:00:00+09:00"))
            .andExpect(jsonPath("$.items[0].outcome").value("FAILED")).andExpect(jsonPath("$.items[0].reason").value("WEATHER_API_UNAVAILABLE"));
        mvc.perform(get(PATH).session(admin.session()).param("toDate","2026-12-02")).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
    }
    @Test void unauthorizedWorkerAndRevokedAdminCannotReadTheFeed() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).session(worker.session())).andExpect(status().isForbidden());
        jdbc.update("update member set role='WORKER' where id=?",admin.id());
        mvc.perform(get(PATH).session(admin.session())).andExpect(status().isForbidden());
    }
    @Test void rejectsMalformedFiltersAndDoesNotExposeOtherAdminOperations() throws Exception {
        for(String cursor:List.of("!","bad","a".repeat(161)))mvc.perform(get(PATH).session(admin.session()).param("cursor",cursor)).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).session(admin.session()).param("scope","SQL")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).session(admin.session()).param("targetId","0")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).session(admin.session()).param("fromDate","2026-02-30")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).session(admin.session()).param("fromDate","2026-12-04").param("toDate","2026-12-03")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).session(admin.session()).param("limit","101")).andExpect(status().isBadRequest());
        mvc.perform(post(PATH).session(admin.session()).with(csrf())).andExpect(status().isForbidden());
    }
    @Test void publicSessionCannotLinkRealStaffToTheSameHistoryPrivateAdminsCanRead() throws Exception {
        long claim=claim();
        insert("insert into claim_history(claim_case_id,actor_id,action,to_status,reason,created_at) values (?,?,'REJECT','REJECTED','보완 요청','2026-12-02 15:00:00')",claim,admin.id());
        weather("2026-12-02 15:01:00");
        var publicSession=(MockHttpSession)mvc.perform(post("/api/auth/admin-demo-session").with(csrf()))
            .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        for(String scope:List.of("CLAIM","WEATHER")) {
            mvc.perform(get(PATH).session(admin.session()).param("scope",scope))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].actorName").value("로그 담당자"))
                .andExpect(jsonPath("$.items[0].actorId").value(admin.id()));
            mvc.perform(get(PATH).session(publicSession).param("scope",scope))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.items").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("로그 담당자"))));
        }
    }
    @Test void scheduledCollectionIsSystemWhileManualRetryRetainsItsPrivateAdmin() throws Exception {
        long systemId=batchActor.memberId();
        weather("2026-12-02 15:00:00",systemId,"477802A001","COLLECT");
        weather("2026-12-02 15:01:00");
        mvc.perform(get(PATH).session(admin.session()).param("scope","WEATHER"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
            .andExpect(jsonPath("$.items[0].action").value("WEATHER_RETRY"))
            .andExpect(jsonPath("$.items[0].actorId").value(admin.id()))
            .andExpect(jsonPath("$.items[0].actorName").value("로그 담당자"))
            .andExpect(jsonPath("$.items[1].action").value("WEATHER_COLLECT"))
            .andExpect(jsonPath("$.items[1].actorId").isEmpty())
            .andExpect(jsonPath("$.items[1].actorName").value("시스템"));
    }
    @Test void publicMonitorShowsRealHistoryWithoutStaffOrFreeTextButLegacyFeedStaysPrivate() throws Exception {
        long claim=claim();
        insert("insert into claim_history(claim_case_id,actor_id,action,to_status,reason,created_at) values (?,?,'HOLD','ON_HOLD','민감한 사유 010-1234-5678','2026-12-02 15:00:00')",claim,admin.id());
        weather("2026-12-02 15:01:00");
        var session=(MockHttpSession)mvc.perform(post("/api/auth/admin-demo-session").with(csrf())).andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        String publicBody=mvc.perform(get(PATH+"/monitor").session(session).param("date","2026-12-03"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.privateDetails").value(false)).andExpect(jsonPath("$.counts.total").value(2))
            .andExpect(jsonPath("$.counts.warn").value(1)).andExpect(jsonPath("$.counts.error").value(1))
            .andExpect(jsonPath("$.buckets.length()").value(24)).andExpect(jsonPath("$.buckets[0].total").value(2))
            .andExpect(jsonPath("$.items[0].code").isEmpty()).andReturn().getResponse().getContentAsString();
        assertThat(publicBody).doesNotContain("로그 담당자","민감한 사유","010-1234-5678","WEATHER_API_UNAVAILABLE");
        mvc.perform(get(PATH).session(session)).andExpect(status().isForbidden());
        mvc.perform(get(PATH+"/monitor").session(admin.session()).param("date","2026-12-03"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.privateDetails").value(true))
            .andExpect(jsonPath("$.items[0].code").value("WEATHER_API_UNAVAILABLE"))
            .andExpect(jsonPath("$.items[1].privateReason").value("민감한 사유 010-1234-5678"));
    }
    @Test void monitorCountsAllRowsAcrossPagesAndKeepsKoreanDateAndLevelHourFilters() throws Exception {
        long claim=claim();
        for(int i=0;i<55;i++)insert("insert into claim_history(claim_case_id,action,to_status,created_at) values (?,'AUTO_RECEIVED','REVIEWING','2026-12-02 15:00:00.123456')",claim);
        weather("2026-12-02 14:59:59.999999",admin.id(),"477802A001","RETRY"); // Previous Korean day, must not be included.
        weather("2026-12-02 15:01:00");
        String body=mvc.perform(get(PATH+"/monitor").session(admin.session()).param("date","2026-12-03"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.counts.total").value(56)).andExpect(jsonPath("$.items.length()").value(50))
            .andExpect(jsonPath("$.hasMore").value(true)).andReturn().getResponse().getContentAsString();
        String cursor=JsonPath.read(body,"$.nextCursor");
        mvc.perform(get(PATH+"/monitor").session(admin.session()).param("date","2026-12-03").param("cursor",cursor))
            .andExpect(status().isOk()).andExpect(jsonPath("$.counts.total").value(56)).andExpect(jsonPath("$.items.length()").value(6));
        mvc.perform(get(PATH+"/monitor").session(admin.session()).param("date","2026-12-03").param("level","ERROR").param("hour","0"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.counts.total").value(56));
        mvc.perform(get(PATH+"/monitor").session(admin.session()).param("date","2026-12-03").param("hour","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(PATH+"/monitor").session(admin.session()).param("date","2026-12-03").param("q","%"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.counts.total").value(0));
    }
    @Test void monitorDoesNotGrantWorkerOrRevokedAdminsAccessAndRejectsInvalidQueries() throws Exception {
        mvc.perform(get(PATH+"/monitor").param("date","2026-12-03")).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH+"/monitor").session(worker.session()).param("date","2026-12-03")).andExpect(status().isForbidden());
        for(String query:List.of("hour=24","level=INVALID","cursor=!","date=2026-02-30","q="+"a".repeat(81))) {
            String url=PATH+"/monitor?"+(query.startsWith("date=")?query:"date=2026-12-03&"+query);
            mvc.perform(get(url).session(admin.session())).andExpect(status().isBadRequest());
        }
        jdbc.update("update member set role='WORKER' where id=?",admin.id());
        mvc.perform(get(PATH+"/monitor").session(admin.session()).param("date","2026-12-03")).andExpect(status().isForbidden());
    }
    @Test void monitorSnapshotTimeUsesTheSameMicrosecondPrecisionAsStoredEventsAndFrontend() {
        var clock=java.time.Clock.fixed(java.time.Instant.parse("2026-12-03T03:00:00.123456789Z"),java.time.ZoneOffset.UTC);
        var monitor=new ActivityMonitorService(memberAccess,jdbc,clock);
        var page=monitor.list(admin.id(),java.time.LocalDate.parse("2026-12-03"),"ALL","ALL","",null,null,50);
        assertThat(page.asOf().toString()).isEqualTo("2026-12-03T12:00:00.123456+09:00");
    }
    @Test void failedBusinessHttpRequestPersistsOnlyAllowlistedMetadata() throws Exception {
        long before=jdbc.queryForObject("select count(*) from operator_failure_log",Long.class);
        mvc.perform(post("/api/contracts?password=DO_NOT_STORE_QUERY").session(worker.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"identityNumber\":\"DO_NOT_STORE_BODY\"}")).andExpect(status().isBadRequest());
        // The HTTP logger commits independently; the test's earlier repeatable-read snapshot must not hide that commit.
        var fresh=new org.springframework.transaction.support.TransactionTemplate(transactions);
        fresh.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Long logged=fresh.execute(s->jdbc.queryForObject("select count(*) from operator_failure_log",Long.class));
        assertThat(logged).isEqualTo(before+1);
        String row=fresh.execute(s->jdbc.queryForMap("select * from operator_failure_log order by id desc limit 1").toString());
        assertThat(row).contains("CONTRACT_REQUEST","WARN","400","/api/contracts").doesNotContain("DO_NOT_STORE","identityNumber","password");
        assertThat(OperatorFailureFilter.operation("GET",PATH+"/monitor")).isNull();
        assertThat(OperatorFailureFilter.operation("POST","/api/auth/login")).isNull();
    }
    private Account account(String role) throws Exception {
        String login="activity-"+UUID.randomUUID();long id=insert("insert into member(login_id,password_hash,name,role) values (?,?,?,?)",login,passwords.encode("test-password"),"로그 담당자",role);
        var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, "test-password")))
            .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        return new Account(id,session);
    }
    private long claim(){
        long product=insert("insert into insurance_product(product_code,name,description,status) values (?,'로그 검증 보험','검증','ACTIVE')","activity-"+UUID.randomUUID());
        long version=insert("insert into product_version(product_id,version_no,sales_start_at,terms_text,premium_terms,eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json) values (?,1,'2026-01-01','약관','{}','[]','{}','{}','{}','{}')",product);
        long contract=insert("insert into insurance_contract(member_id,product_version_id,accepted_at,coverage_from,coverage_to,status) values (?,?,'2026-01-01','2026-01-01','2027-01-01','ACTIVE')",worker.id(),version);
        long link=insert("insert into platform_link(member_id,platform_worker_id,consent_version,consented_at) values (?,?,'test','2026-01-01')",worker.id(),worker.id());
        long event=insert("insert into platform_work_event(platform_link_id,source_change_id,source_version,platform_assignment_id,event_type,reason_code,occurred_at,source_updated_at,work_snapshot) values (?,?,'1',?,'CANCELLED','WEATHER','2026-12-01','2026-12-01','{}')",link,contract,contract);
        return insert("insert into claim_case(contract_id,platform_assignment_id,trigger_event_id,opened_via,work_snapshot,status,opened_at) values (?,?,?,'AUTO','{}','REVIEWING','2026-12-01')",contract,contract,event);
    }
    private void weather(String started){weather(started,admin.id(),"017421F029","RETRY");}
    private void weather(String started,long actorId,String station,String trigger){
        long job=insert("insert into weather_collection_job(station_code,observation_date,state,attempt_count,created_at,updated_at) values (?,'2026-12-02','FAILED',1,?,?)",station,started,started);
        insert("insert into weather_collection_attempt(job_id,attempt_number,requested_by_member_id,request_key,trigger_type,state,started_at,finished_at,error_code) values (?,1,?,?,?,'FAILED',?,?,'WEATHER_API_UNAVAILABLE')",job,actorId,UUID.randomUUID().toString(),trigger,started,started);
    }
    private long insert(String sql,Object...args){var keys=new GeneratedKeyHolder();jdbc.update(connection->{var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);return statement;},keys);return keys.getKey().longValue();}
}
