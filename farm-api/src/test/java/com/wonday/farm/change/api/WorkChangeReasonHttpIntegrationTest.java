package com.wonday.farm.change.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;

import java.net.http.HttpResponse;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;
import static org.mockito.Mockito.when;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.insurance.repository.WorkChangeVersionRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.testsupport.FarmAuthClient;
import com.wonday.farm.testsupport.FarmIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

// 시계와 한 건의 저장 실패만 제어하고 실제 HTTP·Security·MySQL 트랜잭션을 검증한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+WorkChangeReasonHttpIntegrationTest.TOKEN)
class WorkChangeReasonHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="change-reason-integration-only-token";
    private static final String PASSWORD="change-reason-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean(name="insuranceChangeClock") Clock changeClock;
    @MockitoSpyBean WorkChangeVersionRepository versions;
    private final AtomicReference<Instant> now=new AtomicReference<>();
    private final List<FarmAuthClient> clients=new ArrayList<>();
    private Member employer;
    private Member worker;
    private FarmAuthClient owner;
    private long posting;
    private long schedule;
    private long assignment;
    private Instant start;

    @BeforeEach void fixtures() throws Exception {
        employer=account(MemberRole.EMPLOYER);worker=account(MemberRole.WORKER);
        LocalDate date=LocalDate.now(ZoneOffset.UTC).plusDays(30);
        start=date.atTime(8,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        now.set(start.minusSeconds(3600));when(changeClock.instant()).thenAnswer(invocation -> now.get());
        posting=insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,default_headcount,"
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'취소 통합 공고','변경 피드 검증',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        assignment=applyAndSelect(login(worker),schedule)[1];
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}

    @ParameterizedTest @ValueSource(strings={"CANCELLED","EARLY_ENDED"})
    void revisionPreservesOriginalAgreementAndHistoricalEvent(String type) throws Exception {
        initial(type);
        var agreement=jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id");
        var applications=jdbc.queryForList("SELECT * FROM application ORDER BY id");
        var notifications=jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id");
        var original=jdbc.queryForMap("SELECT * FROM work_change WHERE assignment_id=?",assignment);
        var history=jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id");
        now.set(start.plusSeconds(10*86400L).plusNanos(123456789));
        var result=revise(owner,assignment,request("1","OTHER","  보완한 설명  "));
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(JsonPath.<String>read(result.body(),"$.sourceVersion")).isEqualTo("2");
        assertThat(JsonPath.<String>read(result.body(),"$.reasonDetail")).isEqualTo("보완한 설명");
        assertThat(JsonPath.<Object>read(result.body(),"$.weatherReasonCode")).isNull();
        var current=jdbc.queryForMap("SELECT * FROM work_change WHERE assignment_id=?",assignment);
        for(String field:List.of("id","assignment_id","actor_id","change_type","effective_at","recorded_at"))
            assertThat(current.get(field)).as(field).isEqualTo(original.get(field));
        assertThat(current.get("change_type")).isEqualTo(type);
        LocalDateTime updated=jdbc.queryForObject("SELECT updated_at FROM work_change WHERE assignment_id=?",LocalDateTime.class,assignment);
        assertThat(updated).isEqualTo(LocalDateTime.ofInstant(now.get(),ZoneOffset.UTC).withNano(123456000));
        assertThat(jdbc.queryForList("SELECT * FROM work_change_version WHERE source_version=1 ORDER BY id")).isEqualTo(history);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id")).isEqualTo(agreement);
        assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(applications);
        assertThat(jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id")).isEqualTo(notifications);
        assertThat(count("SELECT COUNT(*) FROM work_change_version v JOIN work_change c ON c.id=v.change_id WHERE v.source_version=2"
            + " AND v.sequence_no=2 AND v.reason_code=c.reason_code AND v.reason_detail=c.reason_detail AND v.updated_at=c.updated_at"
            + " AND v.event_time_zone='Asia/Seoul' AND v.assignment_id=?",assignment)).isEqualTo(1);
        assertThat(count("SELECT last_sequence FROM insurance_change_stream WHERE worker_id=?",worker.getId())).isEqualTo(2);
    }

    @Test void currentVersionSameNormalizedContentDoesNotPublishOrReadClock() throws Exception {
        initial("CANCELLED");var saved=events();
        var result=revise(owner,assignment,json(Map.of("expectedSourceVersion","1","reasonCode","WEATHER","weatherReasonCode","WIND","reasonDetail","  최초 사유  ")));
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(JsonPath.<String>read(result.body(),"$.sourceVersion")).isEqualTo("1");
        assertThat(events()).isEqualTo(saved);
        org.mockito.Mockito.verifyNoInteractions(changeClock);
    }

    @ParameterizedTest @ValueSource(strings={"same","different"})
    void staleVersionIsConflictEvenWhenContentMatches(String content) throws Exception {
        initial("CANCELLED");assertThat(revise(owner,assignment,request("1","OTHER","수정")).statusCode()).isEqualTo(200);
        var saved=events();
        error(revise(owner,assignment,request("1","OTHER",content.equals("same")?"수정":"다름")),409,"WORK_CHANGE_VERSION_CONFLICT");
        assertThat(events()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missing","zero","leadingZero","negative","overflow","number","unknown","missingWeather","unexpectedWeather","tooLong"})
    void invalidInputCannotRewriteOriginalOrAppendVersion(String invalid) throws Exception {
        initial("CANCELLED");var saved=events();
        var data=new java.util.LinkedHashMap<String,Object>();data.put("expectedSourceVersion","1");data.put("reasonCode","OTHER");
        switch(invalid){
            case "missing" -> data.remove("expectedSourceVersion");case "zero" -> data.put("expectedSourceVersion","0");
            case "leadingZero" -> data.put("expectedSourceVersion","01");case "negative" -> data.put("expectedSourceVersion","-1");
            case "overflow" -> data.put("expectedSourceVersion","9223372036854775808");case "number" -> data.put("expectedSourceVersion",1);
            case "unknown" -> data.put("reasonCode","UNKNOWN");case "missingWeather" -> data.put("reasonCode","WEATHER");
            case "unexpectedWeather" -> data.put("weatherReasonCode","RAIN");case "tooLong" -> data.put("reasonDetail","가".repeat(501));
            default -> throw new AssertionError(invalid);
        }
        error(revise(owner,assignment,json(data)),400,"INVALID_REQUEST");assertThat(events()).isEqualTo(saved);
    }

    @Test void unicodeDetailAndOmittedDetailReplacementArePreserved() throws Exception {
        initial("CANCELLED");String detail="😀".repeat(500);
        var full=revise(owner,assignment,request("1","OTHER",detail));assertThat(full.statusCode()).as(full.body()).isEqualTo(200);
        assertThat(JsonPath.<String>read(full.body(),"$.reasonDetail")).isEqualTo(detail);
        var cleared=revise(owner,assignment,json(Map.of("expectedSourceVersion","2","reasonCode","OTHER")));
        assertThat(cleared.statusCode()).as(cleared.body()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(cleared.body(),"$.reasonDetail")).isNull();
        assertThat(count("SELECT COUNT(*) FROM work_change_version")).isEqualTo(3);
    }

    @Test void ownerAndWorkerCanReadWithoutPublishingButOtherAccountsCannot() throws Exception {
        initial("CANCELLED");var saved=events();
        var own=owner.get(changePath(assignment));assertThat(own.statusCode()).isEqualTo(200);
        sameBody(own,login(worker).get(changePath(assignment)));
        assertThat(own.headers().firstValue("Cache-Control")).hasValue("no-store");
        for(MemberRole role:List.of(MemberRole.EMPLOYER,MemberRole.WORKER))
            error(login(account(role)).get(changePath(assignment)),404,"WORK_ASSIGNMENT_NOT_FOUND");
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);
        assertThat(anonymous.get(changePath(assignment)).statusCode()).isEqualTo(401);
        assertThat(events()).isEqualTo(saved);
    }

    @Test void writesRequireOwnerEmployerSessionAndCsrf() throws Exception {
        initial("CANCELLED");var saved=events();String body=request("1","OTHER","권한");
        assertThat(owner.put(changePath(assignment)+"/reason","application/json",body,null).statusCode()).isEqualTo(403);
        assertThat(revise(login(worker),assignment,body).statusCode()).isEqualTo(403);
        error(revise(login(account(MemberRole.EMPLOYER)),assignment,body),404,"WORK_ASSIGNMENT_NOT_FOUND");
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);
        assertThat(revise(anonymous,assignment,body).statusCode()).isEqualTo(401);
        assertThat(events()).isEqualTo(saved);
    }

    @Test void missingChangeDoesNotCreateStreamOrEvent() throws Exception {
        var saved=events();error(owner.get(changePath(assignment)),404,"WORK_CHANGE_NOT_FOUND");
        error(revise(owner,assignment,request("1","OTHER","없음")),404,"WORK_CHANGE_NOT_FOUND");
        error(revise(owner,assignment+1000000,request("1","OTHER","없음")),404,"WORK_ASSIGNMENT_NOT_FOUND");
        assertThat(events()).isEqualTo(saved);
    }

    @Test void multipleVersionsRetainOldCursorPagesAndPublishOnlyNewSnapshots() throws Exception {
        initial("CANCELLED");var first=feed(worker.getId(),null,1);assertThat(first.statusCode()).isEqualTo(200);
        String cursor1=JsonPath.read(first.body(),"$.nextCursor");
        now.set(now.get().plusSeconds(1));assertThat(revise(owner,assignment,request("1","OTHER","두 번째")).statusCode()).isEqualTo(200);
        var second=feed(worker.getId(),cursor1,1);assertThat(second.statusCode()).isEqualTo(200);
        String cursor2=JsonPath.read(second.body(),"$.nextCursor");
        now.set(now.get().plusSeconds(1));assertThat(revise(owner,assignment,request("2","FARM_CIRCUMSTANCES","세 번째")).statusCode()).isEqualTo(200);
        var replay=feed(worker.getId(),cursor1,1);assertThat(replay.statusCode()).isEqualTo(200);
        // 새 버전이 생기면 hasMore는 바뀔 수 있지만 과거 항목과 커서 위치는 불변이다.
        assertThat(JsonPath.<Object>read(replay.body(),"$.items")).isEqualTo(JsonPath.<Object>read(second.body(),"$.items"));
        assertThat(JsonPath.<String>read(replay.body(),"$.nextCursor")).isEqualTo(cursor2);
        assertThat(JsonPath.<Boolean>read(replay.body(),"$.hasMore")).isTrue();
        var third=feed(worker.getId(),cursor2,1);assertThat(third.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(first.body(),"$.items[0].reasonDetail")).isEqualTo("최초 사유");
        assertThat(JsonPath.<String>read(second.body(),"$.items[0].reasonDetail")).isEqualTo("두 번째");
        assertThat(JsonPath.<String>read(third.body(),"$.items[0].reasonDetail")).isEqualTo("세 번째");
        for(var page:List.of(first,second,third))assertThat(number(page,"$.items[0].assignmentId")).isEqualTo(assignment);
        assertThat(List.of(JsonPath.<String>read(first.body(),"$.items[0].sourceVersion"),JsonPath.<String>read(second.body(),"$.items[0].sourceVersion"),JsonPath.<String>read(third.body(),"$.items[0].sourceVersion"))).containsExactly("1","2","3");
        assertThat(jdbc.queryForList("SELECT sequence_no FROM work_change_version ORDER BY sequence_no",Long.class)).containsExactly(1L,2L,3L);
        String cursor3=JsonPath.read(third.body(),"$.nextCursor");
        var empty=feed(worker.getId(),cursor3,1);assertThat(JsonPath.<List<Object>>read(empty.body(),"$.items")).isEmpty();
        sameBody(third,feed(worker.getId(),cursor2,1));
    }

    @Test void workerSequenceIsGlobalAcrossAssignmentsWhileSourceVersionIsPerChange() throws Exception {
        initial("CANCELLED");long secondSchedule=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));
        long second=applyAndSelect(login(worker),secondSchedule)[1];
        assertThat(cancel(owner,second,weather("다른 날짜" )).statusCode()).isEqualTo(200);
        assertThat(revise(owner,assignment,request("1","OTHER","첫 근무 보완")).statusCode()).isEqualTo(200);
        var rows=jdbc.queryForList("SELECT assignment_id,source_version,sequence_no FROM work_change_version ORDER BY sequence_no");
        assertThat(rows).containsExactly(Map.of("assignment_id",assignment,"source_version",1L,"sequence_no",1L),Map.of("assignment_id",second,"source_version",1L,"sequence_no",2L),Map.of("assignment_id",assignment,"source_version",2L,"sequence_no",3L));
        var page=feed(worker.getId(),null,2);assertThat(page.statusCode()).isEqualTo(200);assertThat(JsonPath.<Boolean>read(page.body(),"$.hasMore")).isTrue();
        var next=feed(worker.getId(),JsonPath.read(page.body(),"$.nextCursor"),2);assertThat(next.statusCode()).isEqualTo(200);
        assertThat(number(next,"$.items[0].assignmentId")).isEqualTo(assignment);
        assertThat(JsonPath.<String>read(next.body(),"$.items[0].sourceVersion")).isEqualTo("2");
    }

    @Test void versionInsertFailureRollsBackRevisionAndStreamKeepingOldHistory() throws Exception {
        initial("CANCELLED");var saved=events();
        doThrow(new DataIntegrityViolationException("test-only version insertion failure")).when(versions).saveAndFlush(org.mockito.ArgumentMatchers.any());
        error(revise(owner,assignment,request("1","OTHER","롤백")),409,"WORK_STATE_CONFLICT");
        assertThat(events()).isEqualTo(saved);
    }

    @Test @Timeout(45) void concurrentSameVersionUpdatesHaveOneWinnerAndOneConflict() throws Exception {
        initial("CANCELLED");var other=login(employer);var csrf1=owner.csrf();var csrf2=other.csrf();
        var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.put(changePath(assignment)+"/reason","application/json",request("1","OTHER","A"),csrf1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.put(changePath(assignment)+"/reason","application/json",request("1","OTHER","B"),csrf2);});
            try {
                assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();
                var ra=a.get(20,TimeUnit.SECONDS);var rb=b.get(20,TimeUnit.SECONDS);
                assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(200,409);
                error(ra.statusCode()==409?ra:rb,409,"WORK_CHANGE_VERSION_CONFLICT");
                assertThat(count("SELECT COUNT(*) FROM work_change_version")).isEqualTo(2);
                assertThat(count("SELECT source_version FROM work_change WHERE assignment_id=?",assignment)).isEqualTo(2);
                assertThat(count("SELECT last_sequence FROM insurance_change_stream WHERE worker_id=?",worker.getId())).isEqualTo(2);
                assertThat(jdbc.queryForObject("SELECT reason_detail FROM work_change WHERE assignment_id=?",String.class,assignment)).isEqualTo(JsonPath.<String>read((ra.statusCode()==200?ra:rb).body(),"$.reasonDetail"));
            } finally {gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @ParameterizedTest @ValueSource(strings={"source","sequence"})
    void exhaustedVersionCannotRewriteOrPublish(String target) throws Exception {
        initial("CANCELLED");
        if(target.equals("source"))jdbc.update("UPDATE work_change SET source_version=? WHERE assignment_id=?",Long.MAX_VALUE,assignment);
        else jdbc.update("UPDATE insurance_change_stream SET last_sequence=? WHERE worker_id=?",Long.MAX_VALUE,worker.getId());
        var saved=events();String expected=target.equals("source")?Long.toString(Long.MAX_VALUE):"1";
        error(revise(owner,assignment,request(expected,"OTHER","증가 불가")),409,"WORK_CHANGE_VERSION_EXHAUSTED");assertThat(events()).isEqualTo(saved);
    }

    @Test void weatherSubreasonReplacementIsPublishedAsNewImmutableVersion() throws Exception {
        initial("CANCELLED");
        var response=revise(owner,assignment,json(Map.of("expectedSourceVersion","1","reasonCode","WEATHER","weatherReasonCode","RAIN","reasonDetail","비로 보완")));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(JsonPath.<String>read(response.body(),"$.weatherReasonCode")).isEqualTo("RAIN");
        assertThat(jdbc.queryForList("SELECT weather_reason_code FROM work_change_version ORDER BY sequence_no",String.class)).containsExactly("WIND","RAIN");
    }

    @Test void anotherWorkerCannotUseCursorOrReadRevisedInsuranceHistory() throws Exception {
        initial("CANCELLED");assertThat(revise(owner,assignment,request("1","OTHER","보완")).statusCode()).isEqualTo(200);
        var own=feed(worker.getId(),null,1);assertThat(own.statusCode()).isEqualTo(200);
        var stranger=account(MemberRole.WORKER);
        error(feed(stranger.getId(),JsonPath.read(own.body(),"$.nextCursor"),1),400,"INVALID_CURSOR");
        var empty=feed(stranger.getId(),null,100);assertThat(empty.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(empty.body(),"$.items")).isEmpty();
        assertThat(owner.get(feedPath(worker.getId(),null,100)).statusCode()).isEqualTo(401);
    }

    @Test void invalidAssignmentIdentifiersCannotReadOrRewriteHistory() throws Exception {
        initial("CANCELLED");var saved=events();
        for(String id:List.of("0","01","abc","9223372036854775808")) {
            String path="/api/work-assignments/"+id+"/change";
            error(owner.get(path),400,"INVALID_REQUEST");
            error(owner.put(path+"/reason","application/json",request("1","OTHER","대상"),owner.csrf()),400,"INVALID_REQUEST");
        }
        assertThat(events()).isEqualTo(saved);
    }

    private void initial(String type)throws Exception {
        HttpResponse<String> response;
        if(type.equals("CANCELLED"))response=cancel(owner,assignment,weather("최초 사유"));
        else {now.set(start.plusSeconds(7200));response=owner.post("/api/work-assignments/"+assignment+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","WEATHER","weatherReasonCode","WIND","reasonDetail","최초 사유")),owner.csrf());}
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        org.mockito.Mockito.clearInvocations(changeClock);
    }
    private static String changePath(long id){return "/api/work-assignments/"+id+"/change";}
    private static String request(String version,String reason,String detail){return json(Map.of("expectedSourceVersion",version,"reasonCode",reason,"reasonDetail",detail));}
    private HttpResponse<String> revise(FarmAuthClient client,long id,String body)throws Exception{return client.put(changePath(id)+"/reason","application/json",body,client.csrf());}
    private Member account(MemberRole role){return members.saveAndFlush(new Member("cancel-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"취소 통합 계정",role));}
    private FarmAuthClient login(Member member)throws Exception{
        var client=new FarmAuthClient(port);clients.add(client);assertThat(client.login(member.getLoginId(),PASSWORD,client.csrf()).statusCode()).isEqualTo(204);return client;
    }
    private long createSchedule(LocalDate date){return insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,status,terms_version) VALUES (?,?,?,?,'OPEN',1)",posting,date,date.atTime(8,0),date.atTime(17,0));}
    private long[] applyAndSelect(FarmAuthClient client,long s)throws Exception{
        var applied=client.post("/api/job-postings/"+posting+"/applications","application/json",
            json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),client.csrf(),Map.of("Idempotency-Key",UUID.randomUUID().toString()));
        assertThat(applied.statusCode()).as(applied.body()).isEqualTo(201);long app=number(applied,"$.applications[0].applicationId");
        var selected=owner.post("/api/job-postings/"+posting+"/schedules/"+s+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",1)),owner.csrf());
        assertThat(selected.statusCode()).as(selected.body()).isEqualTo(201);return new long[]{app,number(selected,"$.assignmentId")};
    }
    private long insert(String sql,Object...args){var keys=new GeneratedKeyHolder();jdbc.update(connection->{var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);return statement;},keys);return java.util.Objects.requireNonNull(keys.getKey()).longValue();}
    private static String cancellation(long id){return "/api/work-assignments/"+id+"/cancellation";}
    private static String weather(String detail){return json(Map.of("reasonCode","WEATHER","weatherReasonCode","WIND","reasonDetail",detail));}
    private HttpResponse<String> cancel(FarmAuthClient c,long id,String body)throws Exception{return c.post(cancellation(id),"application/json",body,c.csrf());}
    private static String feedPath(long worker,String cursor,int limit){return "/api/internal/insurance/workers/"+worker+"/work-changes?limit="+limit+(cursor==null?"":"&cursor="+cursor);}
    private HttpResponse<String> feed(long id,String cursor,int limit)throws Exception{
        var service=new FarmAuthClient(port);clients.add(service);return service.get(feedPath(id,cursor,limit),"Authorization","Bearer "+TOKEN);
    }
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private List<Object> events(){return List.of(jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"),jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id"));}
    private static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    private static void sameBody(HttpResponse<String> a,HttpResponse<String> b){assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));}
    private static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(JsonPath.<String>read(r.body(),"$.code")).isEqualTo(code);}
}
