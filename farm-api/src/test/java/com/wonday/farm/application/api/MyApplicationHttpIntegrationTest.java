package com.wonday.farm.application.api;

import static org.assertj.core.api.Assertions.assertThat;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;

import java.net.http.HttpResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.application.validation.ApplicationHistoryCursor;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.testsupport.FarmAuthClient;
import com.wonday.farm.testsupport.FarmIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

// 정식 HTTP·Security·네이티브 SQL·매퍼를 함께 검증한다.
// 업무 전이는 정식 API, 동일 시각/과거 자료/손상 자료는 명시적 JDBC fixture다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MyApplicationHttpIntegrationTest extends FarmIntegrationTestSupport {
    private static final String ROOT = "/api/me/applications";
    private static final String PASSWORD = "my-application-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    private final List<FarmAuthClient> clients = new ArrayList<>();
    private Member worker;
    private Member employer;
    private FarmAuthClient me;
    private FarmAuthClient owner;
    private long posting;
    private long first;
    private long second;
    private LocalDate day;

    @BeforeEach void fixtures() throws Exception {
        employer = account(MemberRole.EMPLOYER);
        worker = account(MemberRole.WORKER);
        posting = insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,"
            + "default_headcount,default_daily_wage,time_zone,work_group_id,latitude,longitude) "
            + "VALUES (?,'내 지원 조회 통합 공고','지원 당시 작업 내용','TEST-CROP','경기도 이천시 가상 작업지',"
            + "2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)", employer.getId());
        day = LocalDate.now(ZoneOffset.UTC).plusDays(30);
        first = schedule(day);
        second = schedule(day.plusDays(1));
        me = login(worker);
        owner = login(employer);
    }
    @AfterEach void closeClients() { clients.forEach(FarmAuthClient::close); }

    @Test void emptyListSummaryAndHistoryAreNotSyntheticApplications() throws Exception {
        var list = get(""); assertIds(list);
        value(list,"$.hasMore",false); value(list,"$.nextCursor",null);
        var summary = get("/summary"); value(summary,"$.totalCount",0);
        error(me.get(ROOT + "/999999999"),404,"APPLICATION_NOT_FOUND");
    }

    @Test void withdrawnFilterUsesReasonAndExcludesOrdinaryNotSelectedRows() throws Exception {
        long withdrawn = apply(me,first); withdraw(withdrawn);
        long ordinary = apply(me,second);
        // 일반 모집 마감으로 실제 NOT_SELECTED/RECRUITMENT_CLOSED를 만든다.
        closeRecruitment(second);
        assertIds(get("?status=WITHDRAWN"),withdrawn);
        var item = get("?status=WITHDRAWN");
        value(item,"$.items[0].displayStatus","NOT_SELECTED");
        value(item,"$.items[0].applicationStatus","NOT_SELECTED");
        value(item,"$.items[0].notSelectedReasonCode","WORKER_WITHDRAWN");
        assertIds(get("?status=NOT_SELECTED"),ordinary);
        assertIds(get("?status=PENDING"));
        assertThat(ids(get("?status=ALL"))).containsExactlyInAnyOrder(withdrawn,ordinary);
    }

    @Test void withdrawnDateRangeIncludesBothEndpointsAndExcludesOtherDates() throws Exception {
        long a=apply(me,first), b=apply(me,second), c=apply(me,schedule(day.plusDays(2)));
        withdraw(a); withdraw(b); withdraw(c);
        assertThat(ids(get(range("WITHDRAWN",day,day.plusDays(1))))).containsExactlyInAnyOrder(a,b);
        assertIds(get(range("WITHDRAWN",day,day)),a);
    }

    @Test void currentListSummaryAndPastDetailSeparateReapplicationRounds() throws Exception {
        long old=apply(me,first); withdraw(old); long current=apply(me,first);
        assertIds(get(""),current); value(get("/summary"),"$.totalCount",1);
        var previous=get("/"+old); value(previous,"$.current",false);
        value(previous,"$.applicationRound",1); value(previous,"$.notSelectedReasonCode","WORKER_WITHDRAWN");
        value(get("/"+current),"$.applicationRound",2);
        assertIds(get("?status=WITHDRAWN"));
        var history=get("/"+current+"/history"); assertIds(history,old);
        value(history,"$.currentApplicationId",current); value(history,"$.items[0].current",false);
        assertThat(JsonPath.<Object>read(get("/"+old+"/history").body(),"$"))
            .isEqualTo(JsonPath.<Object>read(history.body(),"$"));
    }

    @Test void historyPagesUseRoundDescendingAndNeverReturnCurrentOrOtherSchedule() throws Exception {
        long one=apply(me,first); withdraw(one); long two=apply(me,first); withdraw(two);
        long current=apply(me,first); apply(me,second);
        var page=get("/"+current+"/history?limit=1"); assertIds(page,two); value(page,"$.hasMore",true);
        var last=get("/"+current+"/history?limit=1&cursor="+cursor(page));
        assertIds(last,one); value(last,"$.hasMore",false); value(last,"$.nextCursor",null);
        value(last,"$.currentApplicationId",current);
    }

    @Test void sameTimestampPagesUseIdDescendingWithoutOverlapOrOmission() throws Exception {
        long a=apply(me,first), b=apply(me,second), c=apply(me,schedule(day.plusDays(2)));
        LocalDateTime tied=day.minusDays(10).atTime(12,34,56,123456000);
        jdbc.update("UPDATE application SET applied_at_utc=? WHERE worker_id=?",tied,worker.getId());
        var page=get("?limit=2"); assertIds(page,c,b); value(page,"$.hasMore",true);
        var last=get("?limit=2&cursor="+cursor(page)); assertIds(last,a);
        value(last,"$.hasMore",false); value(last,"$.nextCursor",null);
    }

    @Test void cursorAnchorCanBecomePastRoundWithoutLosingOriginalBoundary() throws Exception {
        long older=apply(me,first), anchor=apply(me,second);
        jdbc.update("UPDATE application SET applied_at_utc=? WHERE id=?",LocalDateTime.now(ZoneOffset.UTC).minusDays(3),older);
        jdbc.update("UPDATE application SET applied_at_utc=? WHERE id=?",LocalDateTime.now(ZoneOffset.UTC).minusDays(2),anchor);
        var page=get("?limit=1"); assertIds(page,anchor);
        withdraw(anchor); long replacement=apply(me,second);
        assertIds(get("?limit=1&cursor="+cursor(page)),older);
        assertThat(ids(get(""))).containsExactly(replacement,older);
    }

    @ParameterizedTest @ValueSource(strings={"worker","filter","range","scope","missingAnchor"})
    void cursorCannotCrossOwnerFilterDateScopeOrMissingAnchor(String kind) throws Exception {
        long a=apply(me,first); apply(me,second);
        String token=cursor(get("?limit=1"));
        String query="?limit=1&cursor="+token;
        FarmAuthClient client=me;
        switch(kind) {
            case "worker" -> client=login(account(MemberRole.WORKER));
            case "filter" -> query+="&status=PENDING";
            case "range" -> query+="&fromDate="+day+"&toDate="+day.plusDays(1);
            case "scope" -> query="/"+a+"/history?cursor="+token;
            case "missingAnchor" -> query="?cursor="+ApplicationHistoryCursor.encode(worker.getId(),"LIST",0,"ALL",999999999L);
            default -> throw new AssertionError(kind);
        }
        error(client.get(ROOT+query),400,"INVALID_CURSOR");
    }

    @Test void rangedCursorContinuesOnlyWithSameRange() throws Exception {
        long a=apply(me,first); long b=apply(me,second);
        jdbc.update("UPDATE application SET applied_at_utc=? WHERE worker_id=?",day.minusDays(2).atStartOfDay(),worker.getId());
        String range=range("ALL",day,day.plusDays(1));
        var page=get(range+"&limit=1"); assertIds(page,b);
        assertIds(get(range+"&limit=1&cursor="+cursor(page)),a);
        error(me.get(ROOT+range("ALL",day,day.plusDays(2))+"&cursor="+cursor(page)),400,"INVALID_CURSOR");
        error(me.get(ROOT+"?cursor="+cursor(page)),400,"INVALID_CURSOR");
    }

    @ParameterizedTest @ValueSource(strings={"status=WITHDRAWN&status=PENDING","status=UNKNOWN","limit=0","limit=101",
        "limit=1&limit=2","fromDate=2030-01-01","fromDate=2030-02-30&toDate=2030-03-01",
        "fromDate=2030-02-02&toDate=2030-02-01","fromDate=2030-1-01&toDate=2030-01-02",
        "fromDate=2030-01-01&fromDate=2030-01-01&toDate=2030-01-02"})
    void invalidFiltersDatesAndDuplicateParametersAreRejected(String query) throws Exception {
        apply(me,first); var before=snapshot();
        error(me.get(ROOT+"?"+query),400,"INVALID_REQUEST"); assertThat(snapshot()).isEqualTo(before);
    }

    @Test void pendingRangeUsesLatestDateAfterRealScheduleUpdate() throws Exception {
        long id=apply(me,first); updateSchedule(first,day.plusDays(3),1);
        assertIds(get(range("PENDING",day,day)));
        var list=get(range("PENDING",day.plusDays(3),day.plusDays(3))); assertIds(list,id);
        value(list,"$.items[0].cardSummary.source","LATEST");
        value(list,"$.items[0].cardSummary.workDate",day.plusDays(3).toString());
        value(get("/summary"),"$.totalCount",1);
    }

    @Test void detailComparesOriginalAndLatestWithoutFillingMissingHistoricalFields() throws Exception {
        long id=apply(me,first); updateSchedule(first,day.plusDays(3),1);
        var detail=get("/"+id);
        value(detail,"$.conditionComparisonStatus","CHANGED");
        value(detail,"$.appliedTermsVersion",1); value(detail,"$.latestTermsVersion",2);
        value(detail,"$.appliedConditions.workDate",day.toString());
        value(detail,"$.latestConditions.workDate",day.plusDays(3).toString());
        value(detail,"$.appliedConditions.plannedStartAt",day+"T08:00:00+09:00");
        value(detail,"$.latestConditions.plannedStartAt",day.plusDays(3)+"T09:00:00+09:00");
        assertThat(JsonPath.<List<String>>read(detail.body(),"$.changedFields"))
            .contains("workDate","plannedStartAt","plannedEndAt").doesNotContain("latitude","longitude","description");
        value(detail,"$.comparisonComplete",false);
        for(String field:List.of("latitude","longitude","description")) value(detail,"$.appliedConditions."+field,null);
        assertThat(JsonPath.<List<String>>read(detail.body(),"$.unavailableComparisonFields"))
            .contains("latitude","longitude","description");
        value(detail,"$.conditionConfirmation.latestTermsConfirmed",false);
    }

    @Test void explicitReconfirmationDoesNotRewriteAppliedVersionOrCreateDuplicateListRows() throws Exception {
        long id=apply(me,first); updateSchedule(first,day.plusDays(3),1); confirm(id,2);
        updateSchedule(first,day.plusDays(4),2); confirm(id,3);
        var detail=get("/"+id);
        value(detail,"$.appliedTermsVersion",1); value(detail,"$.latestTermsVersion",3);
        value(detail,"$.conditionComparisonStatus","CHANGED");
        value(detail,"$.conditionConfirmation.source","RECONFIRMATION");
        value(detail,"$.conditionConfirmation.acknowledgedTermsVersion",3);
        value(detail,"$.conditionConfirmation.latestTermsConfirmed",true);
        value(detail,"$.appliedConditions.workDate",day.toString());
        assertIds(get(""),id); value(get("/summary"),"$.totalCount",1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM application_condition_acknowledgement WHERE application_id=?",Long.class,id)).isEqualTo(2);
    }

    @Test void unknownLegacyApplicationDoesNotInventUtcOrOriginalConditions() throws Exception {
        long id=apply(me,first);
        // V12 이전 형태의 자료를 재현한다. 실제 신규 접수 경로가 NULL을 만든다고 주장하지 않는다.
        jdbc.update("UPDATE application SET applied_at_utc=NULL,applied_terms_version=NULL WHERE id=?",id);
        var detail=get("/"+id); value(detail,"$.appliedAt",null);
        value(detail,"$.appliedTimeBasis","LEGACY_LOCAL_UNKNOWN_ZONE");
        value(detail,"$.conditionComparisonStatus","UNKNOWN");
        value(detail,"$.appliedConditions.availability","UNAVAILABLE");
        value(detail,"$.appliedConditions.workDate",null); value(detail,"$.comparisonComplete",false);
        assertThat(JsonPath.<Object>read(detail.body(),"$.legacyAppliedAt")).isNotNull();
        assertIds(get(""),id);
    }

    @Test void missingHistoricalRevisionDoesNotSubstituteLatestValues() throws Exception {
        long id=apply(me,first);
        // 이력 없는 구자료 fixture: 정상 수정 API의 동작과 구분한다.
        jdbc.update("UPDATE work_schedule SET terms_version=2 WHERE id=?",first);
        var detail=get("/"+id); value(detail,"$.conditionComparisonStatus","CHANGED");
        value(detail,"$.appliedConditions.availability","UNAVAILABLE");
        value(detail,"$.appliedConditions.plannedStartAt",null);
        value(detail,"$.latestConditions.workDate",day.toString());
    }

    @Test void confirmedRangeAndCardUseAgreementDateRatherThanCurrentRecruitmentDate() throws Exception {
        long id=apply(me,first); select(id,first);
        // 신규 서비스는 확정 후 일정 수정을 거절한다. 과거 불일치 자료만 JDBC로 재현한다.
        jdbc.update("UPDATE work_schedule SET work_date=? WHERE id=?",day.plusDays(3),first);
        var list=get(range("CONFIRMED",day,day)); assertIds(list,id);
        value(list,"$.items[0].workDate",day.plusDays(3).toString());
        value(list,"$.items[0].cardSummary.workDate",day.toString());
        value(list,"$.items[0].cardSummary.source","AGREED");
        assertIds(get(range("CONFIRMED",day.plusDays(3),day.plusDays(3))));
        value(get("/"+id),"$.assignment.agreedConditions.workDate",day.toString());
    }

    @Test void withdrawnReasonKeepsPriorityOverRemovedSchedule() throws Exception {
        long id=apply(me,first); withdraw(id);
        var result=owner.post(schedulePath(first)+"/cancel","application/json",json(Map.of("expectedTermsVersion",1)),owner.csrf());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertIds(get("?status=WITHDRAWN"),id); assertIds(get("?status=CANCELLED"));
        value(get("/"+id),"$.displayStatus","NOT_SELECTED");
    }

    @Test void anotherWorkerCannotReadDetailHistoryOrAffectOwnSummary() throws Exception {
        long id=apply(me,first); var other=login(account(MemberRole.WORKER));
        assertIds(ok(other.get(ROOT)));
        value(ok(other.get(ROOT+"/summary")),"$.totalCount",0);
        for(String path:List.of("/"+id,"/"+id+"/history","/999999999"))
            error(other.get(ROOT+path),404,"APPLICATION_NOT_FOUND");
        for(var client:List.of(owner,anonymous()))
            for(String path:List.of("","/summary","/"+id,"/"+id+"/history"))
                assertThat(client.get(ROOT+path).statusCode()).isEqualTo(client==owner?403:401);
    }

    @Test void historyCursorCannotCrossSchedulesOrPointAtCurrentRound() throws Exception {
        long old=apply(me,first); withdraw(old); long old2=apply(me,first); withdraw(old2);
        long current=apply(me,first), other=apply(me,second);
        String token=cursor(get("/"+current+"/history?limit=1"));
        error(me.get(ROOT+"/"+other+"/history?cursor="+token),400,"INVALID_CURSOR");
        String forged=ApplicationHistoryCursor.encode(worker.getId(),"HISTORY",first,"ALL",current);
        error(me.get(ROOT+"/"+current+"/history?cursor="+forged),400,"INVALID_CURSOR");
        assertIds(get("/"+current+"/history"),old2,old);
    }

    @Test void exactPageSizeHasNoPhantomNextCursorAndSummaryIgnoresFilters() throws Exception {
        long a=apply(me,first), b=apply(me,second); withdraw(a);
        var page=get("?limit=2");
        assertThat(ids(page)).containsExactlyInAnyOrder(a,b);
        value(page,"$.hasMore",false); value(page,"$.nextCursor",null);
        assertIds(get(range("WITHDRAWN",day,day)),a);
        assertIds(get(range("ALL",day.plusDays(5),day.plusDays(6))));
        value(get("/summary"),"$.totalCount",2);
    }

    @Test void allReadEndpointsAreNoStoreAndPreserveDatabaseState() throws Exception {
        long old=apply(me,first); withdraw(old); long current=apply(me,first);
        var before=snapshot();
        for(String path:List.of("","/summary","/"+old,"/"+current,"/"+current+"/history")) get(path);
        assertThat(snapshot()).isEqualTo(before);
    }

    private HttpResponse<String> get(String suffix) throws Exception { return ok(me.get(ROOT+suffix)); }
    private static HttpResponse<String> ok(HttpResponse<String> result) {
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store"); return result;
    }
    private static List<Long> ids(HttpResponse<String> response) {
        return JsonPath.<List<Number>>read(response.body(),"$.items[*].applicationId").stream().map(Number::longValue).toList();
    }
    private static void assertIds(HttpResponse<String> response,Long... expected) { assertThat(ids(response)).containsExactly(expected); }
    private static void value(HttpResponse<String> r,String path,Object expected) {
        Object actual=JsonPath.read(r.body(),path);
        if(expected instanceof Number n) assertThat(((Number)actual).longValue()).as(path).isEqualTo(n.longValue());
        else assertThat(actual).as(path).isEqualTo(expected);
    }
    private static String cursor(HttpResponse<String> r) {
        String token=JsonPath.read(r.body(),"$.nextCursor"); assertThat(token).isNotBlank();
        return URLEncoder.encode(token,StandardCharsets.UTF_8);
    }
    private static String range(String status,LocalDate from,LocalDate to) {return "?status="+status+"&fromDate="+from+"&toDate="+to;}
    private static void error(HttpResponse<String> r,int status,String code) {
        assertThat(r.statusCode()).as(r.body()).isEqualTo(status); value(r,"$.code",code);
        assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");
    }
    private Member account(MemberRole role) {return members.saveAndFlush(new Member("my-app-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"내 지원 통합 계정",role));}
    private FarmAuthClient anonymous() {var c=new FarmAuthClient(port); clients.add(c); return c;}
    private FarmAuthClient login(Member member) throws Exception {
        var c=anonymous(); assertThat(c.login(member.getLoginId(),PASSWORD,c.csrf()).statusCode()).isEqualTo(204); return c;
    }
    private long schedule(LocalDate date) {
        return insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,status,terms_version) VALUES (?,?,?,?,'OPEN',1)",posting,date,date.atTime(8,0),date.atTime(17,0));
    }
    private String schedulePath(long s) {return "/api/job-postings/"+posting+"/schedules/"+s;}
    private long apply(FarmAuthClient client,long s) throws Exception {
        var r=client.post("/api/job-postings/"+posting+"/applications","application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),client.csrf(),Map.of("Idempotency-Key",UUID.randomUUID().toString()));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        return ((Number)JsonPath.read(r.body(),"$.applications[0].applicationId")).longValue();
    }
    private void withdraw(long id) throws Exception {assertThat(me.post(ROOT+"/"+id+"/withdrawal","application/json","",me.csrf()).statusCode()).isEqualTo(200);}
    private void closeRecruitment(long s) throws Exception {
        String path=schedulePath(s)+"/recruitment-close"; var preview=ok(owner.get(path+"/preview"));
        var r=owner.post(path,"application/json",json(Map.of("expectedTargetsVersion",JsonPath.<String>read(preview.body(),"$.targetsVersion"))),owner.csrf(),Map.of("Idempotency-Key",UUID.randomUUID().toString()));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }
    private void select(long id,long s) throws Exception {
        var r=owner.post(schedulePath(s)+"/applications/"+id+"/selection","application/json",json(Map.of("termsVersion",1)),owner.csrf());
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
    }
    private void updateSchedule(long s,LocalDate date,int version) throws Exception {
        var r=owner.put(schedulePath(s),"application/json",json(Map.of("expectedTermsVersion",version,"workDate",date.toString(),"plannedStartAt",date.atTime(9,0).toString(),"plannedEndAt",date.atTime(18,0).toString())),owner.csrf());
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200); value(r,"$.termsVersion",version+1);
    }
    private void confirm(long id,int version) throws Exception {
        var r=me.post(ROOT+"/"+id+"/condition-confirmation","application/json",json(Map.of("termsVersion",version)),me.csrf());
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }
    private long insert(String sql,Object...args) {
        var keys=new GeneratedKeyHolder(); jdbc.update(connection->{var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);
            for(int i=0;i<args.length;i++) statement.setObject(i+1,args[i]);return statement;},keys);
        return java.util.Objects.requireNonNull(keys.getKey()).longValue();
    }
    private List<Object> snapshot() {
        var saved=new ArrayList<Object>();
        for(String table:List.of("application","application_receipt","work_schedule","work_schedule_revision","work_assignment", "work_change","work_change_version","application_condition_acknowledgement","farm_notification","recruitment_closure","recruitment_close_receipt"))
            saved.add(jdbc.queryForList("SELECT * FROM "+table+" ORDER BY id"));
        return saved;
    }
}
