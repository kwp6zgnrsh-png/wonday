package com.wonday.farm.change.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;

import java.net.http.HttpResponse;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

// 시계만 제어하고 HTTP·Security·서비스·DB·보험 피드는 실제 구현을 사용한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+WorkEarlyEndHttpIntegrationTest.TOKEN)
class WorkEarlyEndHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="work-early-end-integration-only-token";
    private static final String PASSWORD="early-end-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    // 보험 변경 Clock 한 개만 교체한다. jobClock과 제품/격리 설정은 바꾸지 않는다.
    @MockitoBean(name="insuranceChangeClock") Clock changeClock;
    @MockitoSpyBean WorkChangeVersionRepository versions;
    private final AtomicReference<Instant> now=new AtomicReference<>();
    private final List<FarmAuthClient> clients=new ArrayList<>();
    private Member employer;
    private Member worker;
    private FarmAuthClient owner;
    private long posting;
    private long schedule;
    private long application;
    private long assignment;
    private Instant start;
    private Instant end;
    private OffsetDateTime actual;

    @BeforeEach void fixtures() throws Exception {
        employer=account(MemberRole.EMPLOYER);worker=account(MemberRole.WORKER);
        LocalDate date=LocalDate.now(ZoneOffset.UTC).plusDays(30);
        start=date.atTime(8,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        end=date.atTime(17,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        now.set(start.plusSeconds(7200));when(changeClock.instant()).thenAnswer(invocation -> now.get());
        actual=start.plusSeconds(3600).plusNanos(123456000).atOffset(ZoneOffset.ofHours(9));
        posting=insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,default_headcount,"
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'조기 종료 통합 공고','시각과 변경 검증',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        long[] confirmed=applyAndSelect(login(worker),schedule);application=confirmed[0];assignment=confirmed[1];
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}

    @Test void earlyEndCommitsActualInstantVersionNotificationAndMatchingInsuranceFeed() throws Exception {
        var agreement=jdbc.queryForList("SELECT * FROM work_assignment");
        var result=finish(owner,assignment,request(actual,"  작업 중단  "));
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(JsonPath.<String>read(result.body(),"$.changeType")).isEqualTo("EARLY_ENDED");
        assertThat(JsonPath.<String>read(result.body(),"$.reasonCode")).isEqualTo("WEATHER");
        assertThat(JsonPath.<String>read(result.body(),"$.weatherReasonCode")).isEqualTo("RAIN");
        assertThat(JsonPath.<String>read(result.body(),"$.reasonDetail")).isEqualTo("작업 중단");
        assertThat(JsonPath.<String>read(result.body(),"$.sourceVersion")).isEqualTo("1");
        assertThat(OffsetDateTime.parse(JsonPath.read(result.body(),"$.effectiveAt")).toInstant()).isEqualTo(actual.toInstant());
        assertThat(OffsetDateTime.parse(JsonPath.read(result.body(),"$.recordedAt")).toInstant()).isEqualTo(now.get());
        var stored=jdbc.queryForObject("SELECT effective_at FROM work_change WHERE assignment_id=?",
            (rows,n)->rows.getObject(1,LocalDateTime.class),assignment);
        assertThat(stored).isEqualTo(LocalDateTime.ofInstant(actual.toInstant(),ZoneOffset.UTC));
        long change=number(result,"$.changeId");
        assertThat(count("SELECT COUNT(*) FROM work_change c JOIN work_change_version v ON v.change_id=c.id"
            + " WHERE c.id=? AND c.assignment_id=? AND c.actor_id=? AND c.change_type='EARLY_ENDED'"
            + " AND c.source_version=1 AND c.reason_code='WEATHER' AND c.weather_reason_code='RAIN'"
            + " AND c.reason_detail='작업 중단' AND c.effective_at<c.recorded_at AND c.recorded_at=c.updated_at"
            + " AND v.worker_id=? AND v.assignment_id=c.assignment_id AND v.source_version=c.source_version"
            + " AND v.sequence_no=1 AND v.change_type=c.change_type AND v.reason_code=c.reason_code"
            + " AND v.weather_reason_code=c.weather_reason_code AND v.reason_detail=c.reason_detail"
            + " AND v.event_time_zone='Asia/Seoul' AND v.effective_at=c.effective_at"
            + " AND v.recorded_at=c.recorded_at AND v.updated_at=c.updated_at",change,assignment,employer.getId(),worker.getId())).isEqualTo(1);
        assertOneEvent();
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='EARLY_ENDED' AND recipient_id=? AND recipient_role='WORKER'"
            + " AND application_id=? AND event_key=? AND title='조기 종료 통합 공고' AND job_posting_id=? AND work_schedule_id=?"
            + " AND work_date=(SELECT agreed_work_date FROM work_assignment WHERE id=?) AND worker_name IS NULL",
            worker.getId(),application,"change:"+change,posting,schedule,assignment)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(agreement);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='SELECTED' AND is_current=1",application)).isEqualTo(1);
        var feed=feed();assertThat(feed.statusCode()).as(feed.body()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(feed.body(),"$.items")).hasSize(1);
        assertThat(JsonPath.<Object>read(feed.body(),"$.items[0]")).isEqualTo(JsonPath.<Object>read(result.body(),"$"));
    }

    @ParameterizedTest @ValueSource(strings={"notStarted","beforeStart","atEnd","afterEnd","future","afterDeadline"})
    void invalidTimeBoundariesCreateNoChangeVersionOrNotification(String boundary) throws Exception {
        OffsetDateTime at=actual;int status=400;String code="INVALID_REQUEST";
        switch(boundary){
            case "notStarted" -> {now.set(start.minusNanos(1));at=start.atOffset(ZoneOffset.UTC);status=409;code="WORK_NOT_STARTED";}
            case "beforeStart" -> at=start.minusNanos(1000).atOffset(ZoneOffset.UTC);
            case "atEnd" -> {now.set(end.plusSeconds(3600));at=end.atOffset(ZoneOffset.UTC);}
            case "afterEnd" -> {now.set(end.plusSeconds(3600));at=end.plusNanos(1000).atOffset(ZoneOffset.UTC);}
            case "future" -> at=now.get().plusNanos(1000).atOffset(ZoneOffset.UTC);
            case "afterDeadline" -> {now.set(end.plusSeconds(86400).plusNanos(1));status=409;code="EARLY_END_DEADLINE_PASSED";}
            default -> throw new AssertionError(boundary);
        }
        var agreement=jdbc.queryForList("SELECT * FROM work_assignment");
        error(finish(owner,assignment,request(at,"경계")),status,code);
        assertNoEvents();assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(agreement);
    }

    @ParameterizedTest @ValueSource(strings={"atStart","atNow","atDeadline","afterPlannedEnd"})
    void inclusiveStartCurrentTimeAndDeadlineAllowValidActualEnd(String boundary) throws Exception {
        OffsetDateTime at=actual;
        switch(boundary){
            case "atStart" -> {now.set(start);at=start.atOffset(ZoneOffset.UTC);}
            case "atNow" -> at=now.get().atOffset(ZoneOffset.UTC);
            case "atDeadline" -> now.set(end.plusSeconds(86400));
            case "afterPlannedEnd" -> now.set(end.plusSeconds(3600));
            default -> throw new AssertionError(boundary);
        }
        var result=finish(owner,assignment,request(at,"경계 허용"));assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(OffsetDateTime.parse(JsonPath.read(result.body(),"$.effectiveAt")).toInstant()).isEqualTo(at.toInstant());assertOneEvent();
    }

    @Test void sameInstantWithDifferentOffsetReplaysAfterDeadlineWithoutNewFeedVersion() throws Exception {
        var first=finish(owner,assignment,request(actual,"  같은 종료  "));assertThat(first.statusCode()).isEqualTo(200);
        var initialFeed=feed();assertThat(initialFeed.statusCode()).isEqualTo(200);String cursor=JsonPath.read(initialFeed.body(),"$.nextCursor");
        var saved=events();now.set(end.plusSeconds(172800));
        var replay=finish(owner,assignment,request(actual.withOffsetSameInstant(ZoneOffset.UTC),"같은 종료"));
        assertThat(replay.statusCode()).isEqualTo(200);sameBody(first,replay);assertThat(events()).isEqualTo(saved);
        var next=feed(cursor);assertThat(next.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(next.body(),"$.items")).isEmpty();
    }

    @ParameterizedTest @ValueSource(strings={"time","reason","weather","detail"})
    void changedReplayConflictsWithoutOverwritingOriginalEvent(String changed) throws Exception {
        assertThat(finish(owner,assignment,request(actual,"원본")).statusCode()).isEqualTo(200);var saved=events();
        String body=switch(changed){
            case "time" -> request(actual.plusNanos(1000),"원본");
            case "reason" -> body(actual.toString(),"OTHER",null,"원본");
            case "weather" -> body(actual.toString(),"WEATHER","WIND","원본");
            case "detail" -> request(actual,"다른 내용");default -> throw new AssertionError(changed);
        };
        error(finish(owner,assignment,body),409,"EARLY_END_CONTENT_CONFLICT");assertThat(events()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"noOffset","invalidDate","numeric","sevenDigits","null","missing","invalidOffset"})
    void malformedActualEndIsRejectedBeforeRecording(String invalid) throws Exception {
        Object value=switch(invalid){
            case "noOffset" -> "2030-01-01T09:00:00";
            case "invalidDate" -> "2030-02-30T09:00:00+09:00";
            case "numeric" -> 123;
            case "sevenDigits" -> "2030-01-01T09:00:00.1234567+09:00";
            case "null","missing" -> null;
            case "invalidOffset" -> "2030-01-01T09:00:00+25:00";default -> throw new AssertionError(invalid);
        };
        String request=invalid.equals("missing")?json(Map.of("reasonCode","OTHER")):body(value,"OTHER",null,"형식 검증");
        error(finish(owner,assignment,request),400,"INVALID_REQUEST");assertNoEvents();
    }

    @ParameterizedTest @ValueSource(strings={"missingWeather","unknownReason","unexpectedWeather","tooLong","numericReason"})
    void invalidReasonsCannotRecordEarlyEnd(String invalid) throws Exception {
        String request=switch(invalid){
            case "missingWeather" -> body(actual.toString(),"WEATHER",null,"사유");
            case "unknownReason" -> body(actual.toString(),"UNKNOWN",null,"사유");
            case "unexpectedWeather" -> body(actual.toString(),"OTHER","RAIN","사유");
            case "tooLong" -> request(actual,"가".repeat(501));
            case "numericReason" -> body(actual.toString(),1,null,"사유");default -> throw new AssertionError(invalid);
        };
        error(finish(owner,assignment,request),400,"INVALID_REQUEST");assertNoEvents();
    }

    @Test void earlyEndedAssignmentCannotBeChangedToCancellation() throws Exception {
        assertThat(finish(owner,assignment,request(actual,"조기 종료")).statusCode()).isEqualTo(200);var saved=events();
        error(cancel(),409,"WORK_ALREADY_EARLY_ENDED");assertThat(events()).isEqualTo(saved);
    }

    @Test void cancelledAssignmentCannotBeChangedToEarlyEnd() throws Exception {
        now.set(start.minusSeconds(3600));assertThat(cancel().statusCode()).isEqualTo(200);var saved=events();
        now.set(start.plusSeconds(7200));error(finish(owner,assignment,request(actual,"조기 종료")),409,"WORK_ALREADY_CANCELLED");
        assertThat(events()).isEqualTo(saved);
    }

    @Test void completedAssignmentRejectsEarlyEndWithoutAnyEvent() throws Exception {
        // 완료 API 실행 검증은 다음 묶음이다. 여기서는 완료 상태의 거절만 검증한다.
        jdbc.update("UPDATE work_assignment SET completed_at_utc=UTC_TIMESTAMP(6),completed_by=? WHERE id=?",employer.getId(),assignment);
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");
        error(finish(owner,assignment,request(actual,"완료 후")),409,"WORK_ALREADY_COMPLETED");assertNoEvents();
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);
    }

    @Test void csrfRoleLoginAndOwnershipProtectAgreementAndEvents() throws Exception {
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");
        assertThat(owner.post(path(assignment),"application/json",request(actual,"권한"),null).statusCode()).isEqualTo(403);
        assertThat(finish(login(worker),assignment,request(actual,"권한")).statusCode()).isEqualTo(403);
        error(finish(login(account(MemberRole.EMPLOYER)),assignment,request(actual,"권한")),404,"WORK_ASSIGNMENT_NOT_FOUND");
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);
        assertThat(finish(anonymous,assignment,request(actual,"권한")).statusCode()).isEqualTo(401);
        assertNoEvents();assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missing","zero","text"})
    void missingOrMalformedAssignmentIsRejected(String invalid) throws Exception {
        String id=switch(invalid){case "missing"->Long.toString(assignment+1000000);case "zero"->"0";case "text"->"abc";default->throw new AssertionError(invalid);};
        var response=owner.post("/api/work-assignments/"+id+"/early-end","application/json",request(actual,"대상"),owner.csrf());
        error(response,invalid.equals("missing")?404:400,invalid.equals("missing")?"WORK_ASSIGNMENT_NOT_FOUND":"INVALID_REQUEST");assertNoEvents();
    }

    @ParameterizedTest @ValueSource(booleans={true,false}) @Timeout(45)
    void simultaneousEarlyEndRequestsCreateOneEvent(boolean sameContent) throws Exception {
        var a=login(employer);var b=login(employer);var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var one=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");return finish(a,assignment,request(actual,"동시"));});
            var two=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");return finish(b,assignment,request(sameContent?actual:actual.plusNanos(1000),"동시"));});
            try{
                assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var r1=one.get(20,TimeUnit.SECONDS);var r2=two.get(20,TimeUnit.SECONDS);
                if(sameContent){assertThat(r1.statusCode()).isEqualTo(200);assertThat(r2.statusCode()).isEqualTo(200);sameBody(r1,r2);}
                else{assertThat(List.of(r1.statusCode(),r2.statusCode())).containsExactlyInAnyOrder(200,409);error(r1.statusCode()==409?r1:r2,409,"EARLY_END_CONTENT_CONFLICT");}
            }finally{gate.countDown();one.cancel(true);two.cancel(true);pool.shutdownNow();}
        }
        assertOneEvent();
    }

    @Test void cancelledAndEarlyEndedItemsShareOrderedWorkerFeedWithoutLosingTheirTypes() throws Exception {
        long secondSchedule=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));
        long[] second=applyAndSelect(login(worker),secondSchedule);
        // 둘째 근무는 아직 시작 전이므로 같은 현재 시각에 취소 가능하다.
        var cancelled=owner.post("/api/work-assignments/"+second[1]+"/cancellation","application/json",
            json(Map.of("reasonCode","OTHER","reasonDetail","다음 근무 취소")),owner.csrf());
        assertThat(cancelled.statusCode()).as(cancelled.body()).isEqualTo(200);
        var ended=finish(owner,assignment,request(actual,"첫 근무 종료"));assertThat(ended.statusCode()).isEqualTo(200);
        var response=feed();assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(response.body(),"$.items")).hasSize(2);
        assertThat(JsonPath.<Object>read(response.body(),"$.items[0]")).isEqualTo(JsonPath.<Object>read(cancelled.body(),"$"));
        assertThat(JsonPath.<Object>read(response.body(),"$.items[1]")).isEqualTo(JsonPath.<Object>read(ended.body(),"$"));
        assertThat(jdbc.queryForList("SELECT sequence_no FROM work_change_version WHERE worker_id=? ORDER BY sequence_no",Long.class,worker.getId())).containsExactly(1L,2L);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='EARLY_ENDED'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isEqualTo(1);
    }

    @Test void versionStorageFailureRollsBackEarlyEndStreamAndNotification() throws Exception {
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");
        doThrow(new DataIntegrityViolationException("simulated early-end version failure")).when(versions).save(org.mockito.ArgumentMatchers.any());
        error(finish(owner,assignment,request(actual,"롤백")),409,"WORK_STATE_CONFLICT");assertNoEvents();
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);
    }

    private Member account(MemberRole role){return members.saveAndFlush(new Member("early-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"조기 종료 통합 계정",role));}
    private FarmAuthClient login(Member member)throws Exception{var c=new FarmAuthClient(port);clients.add(c);assertThat(c.login(member.getLoginId(),PASSWORD,c.csrf()).statusCode()).isEqualTo(204);return c;}
    private long createSchedule(LocalDate date){return insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,status,terms_version) VALUES (?,?,?,?,'OPEN',1)",posting,date,date.atTime(8,0),date.atTime(17,0));}
    private long[] applyAndSelect(FarmAuthClient c,long s)throws Exception{
        var applied=c.post("/api/job-postings/"+posting+"/applications","application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),c.csrf(),Map.of("Idempotency-Key",UUID.randomUUID().toString()));
        assertThat(applied.statusCode()).as(applied.body()).isEqualTo(201);long app=number(applied,"$.applications[0].applicationId");
        var selected=owner.post("/api/job-postings/"+posting+"/schedules/"+s+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",1)),owner.csrf());
        assertThat(selected.statusCode()).as(selected.body()).isEqualTo(201);return new long[]{app,number(selected,"$.assignmentId")};
    }
    private long insert(String sql,Object...args){var keys=new GeneratedKeyHolder();jdbc.update(c->{var ps=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)ps.setObject(i+1,args[i]);return ps;},keys);return java.util.Objects.requireNonNull(keys.getKey()).longValue();}
    private static String body(Object at,Object reason,Object weather,Object detail){var m=new LinkedHashMap<String,Object>();m.put("actualEndAt",at);m.put("reasonCode",reason);m.put("weatherReasonCode",weather);m.put("reasonDetail",detail);return json(m);}
    private static String request(OffsetDateTime at,String detail){return body(at.toString(),"WEATHER","RAIN",detail);}
    private static String path(long id){return "/api/work-assignments/"+id+"/early-end";}
    private HttpResponse<String> finish(FarmAuthClient c,long id,String body)throws Exception{return c.post(path(id),"application/json",body,c.csrf());}
    private HttpResponse<String> cancel()throws Exception{return owner.post("/api/work-assignments/"+assignment+"/cancellation","application/json",json(Map.of("reasonCode","OTHER","reasonDetail","취소")),owner.csrf());}
    private HttpResponse<String> feed()throws Exception{return feed(null);}
    private HttpResponse<String> feed(String cursor)throws Exception{var c=new FarmAuthClient(port);clients.add(c);return c.get("/api/internal/insurance/workers/"+worker.getId()+"/work-changes?limit=100"+(cursor==null?"":"&cursor="+cursor),"Authorization","Bearer "+TOKEN);}
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private void assertNoEvents(){assertThat(count("SELECT COUNT(*) FROM work_change")).isZero();assertThat(count("SELECT COUNT(*) FROM work_change_version")).isZero();assertThat(count("SELECT COUNT(*) FROM insurance_change_stream")).isZero();assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind IN ('EARLY_ENDED','WORK_CANCELLED')")).isZero();}
    private void assertOneEvent(){assertThat(count("SELECT COUNT(*) FROM work_change WHERE change_type='EARLY_ENDED'")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM work_change_version WHERE change_type='EARLY_ENDED'")).isEqualTo(1);assertThat(jdbc.queryForObject("SELECT last_sequence FROM insurance_change_stream WHERE worker_id=?",Long.class,worker.getId())).isEqualTo(1L);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='EARLY_ENDED'")).isEqualTo(1);}
    private List<Object> events(){return List.of(jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"),jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id"));}
    private static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    private static void sameBody(HttpResponse<String> a,HttpResponse<String> b){assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));}
    private static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(JsonPath.<String>read(r.body(),"$.code")).isEqualTo(code);}
}
