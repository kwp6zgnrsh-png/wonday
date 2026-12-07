package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import com.wonday.farm.notification.NotificationWriter;
import org.springframework.test.util.AopTestUtils;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;

import java.net.http.HttpResponse;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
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

// 실제 HTTP·Security·전용 MySQL에서 모집 상태 전환과 과거 자료 보존을 검증한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+WorkScheduleCancelHttpIntegrationTest.TOKEN)
class WorkScheduleCancelHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="schedule-cancel-integration-only-token";
    private static final String PASSWORD="schedule-cancel-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager entities;
    @MockitoBean(name="jobClock") Clock jobClock;
    @MockitoBean(name="insuranceChangeClock") Clock changeClock;
    @MockitoBean(name="workCompletionClock") Clock completionClock;
    @MockitoBean(name="farmWonbankClock") Clock wonbankClock;
    @MockitoSpyBean NotificationWriter notifications;
    private final AtomicReference<Instant> now=new AtomicReference<>();
    private final List<FarmAuthClient> clients=new ArrayList<>();
    private Member employer;
    private Member worker;
    private FarmAuthClient owner;
    private FarmAuthClient workerClient;
    private long posting;
    private long schedule;
    private long application;
    private Instant start;

    @BeforeEach void fixtures() throws Exception {
        employer=account(MemberRole.EMPLOYER);worker=account(MemberRole.WORKER);
        LocalDate date=LocalDate.now(ZoneOffset.UTC).plusDays(30);
        start=date.atTime(8,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        now.set(start.minusSeconds(3600));when(changeClock.instant()).thenAnswer(invocation -> now.get());
        when(completionClock.instant()).thenAnswer(invocation -> now.get());
        when(wonbankClock.instant()).thenAnswer(invocation -> now.get());
        when(jobClock.instant()).thenAnswer(invocation -> now.get());
        when(jobClock.getZone()).thenReturn(ZoneOffset.UTC);
        posting=insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,default_headcount,"
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'모집 취소 통합 공고','이력 보존',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        workerClient=login(worker);application=apply(workerClient,schedule);
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}






    @Test void removalPreservesAllApplicationsConditionsAndOtherDatesAndOnlyAddsPendingNotice() throws Exception {
        // 같은 근로자의 과거 철회 회차와 현재 재지원도 실제 API로 만든다.
        var withdrawn=workerClient.post("/api/me/applications/"+application+"/withdrawal","application/json","",workerClient.csrf());assertThat(withdrawn.statusCode()).isEqualTo(200);application=apply(workerClient,schedule);
        long other=createSchedule(date().plusDays(1));var otherRow=jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",other);
        var apps=jdbc.queryForList("SELECT * FROM application ORDER BY id");var oldSchedule=stableSchedule();var history=history();
        LocalDateTime previousUpdatedAt=jdbc.queryForObject("SELECT updated_at FROM work_schedule WHERE id=?",LocalDateTime.class,schedule);
        now.set(now.get().plusNanos(123456789));var result=remove(owner,1);success(result,1);
        assertThat(java.time.OffsetDateTime.parse(JsonPath.read(result.body(),"$.cancelledAt")).getOffset()).isEqualTo(ZoneOffset.UTC);
        LocalDateTime stored=jdbc.queryForObject("SELECT cancelled_at FROM work_schedule WHERE id=?",LocalDateTime.class,schedule);assertThat(stored).isEqualTo(LocalDateTime.ofInstant(now.get(),ZoneOffset.UTC).withNano(123456000));
        // DB가 관리하는 감사 시각은 조건 보존 비교와 분리한다. jobClock과 동일하다고 단언하지 않는다.
        LocalDateTime updatedAt=jdbc.queryForObject("SELECT updated_at FROM work_schedule WHERE id=?",LocalDateTime.class,schedule);
        assertThat(updatedAt).isAfterOrEqualTo(previousUpdatedAt);
        assertThat(stableSchedule()).isEqualTo(oldSchedule);assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(apps);assertThat(history()).isEqualTo(history);assertThat(jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",other)).isEqualTo(otherRow);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE event_key=? AND kind='WORK_CANCELLED' AND application_id=? AND recipient_role='WORKER'","cancel:schedule:"+schedule+":1:"+application,application)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isEqualTo(1);
    }

    @Test void alreadyCancelledAssignmentsRemainWhilePendingApplicationsAreNotRejected() throws Exception {
        long assignment=select(application,schedule);assertThat(cancel(owner,assignment,weather("기존 개인 취소")).statusCode()).isEqualTo(200);
        long pending=apply(login(account(MemberRole.WORKER)),schedule);var apps=jdbc.queryForList("SELECT * FROM application ORDER BY id");var original=history();
        success(remove(owner,1),1);assertThat(history()).isEqualTo(original);assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(apps);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='PENDING' AND not_selected_reason_code IS NULL",pending)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM work_change")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isEqualTo(2);
    }

    @ParameterizedTest @ValueSource(strings={"OPEN","PAUSED","CLOSED"})
    void permittedStatusesPreservePastClosureButReleaseCurrentClosureLink(String status) throws Exception {
        if(status.equals("CLOSED"))closeRecruitment();else jdbc.update("UPDATE work_schedule SET status=? WHERE id=?",status,schedule);
        var original=history();var apps=jdbc.queryForList("SELECT * FROM application ORDER BY id");
        success(remove(owner,1),1);assertThat(history()).isEqualTo(original);assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(apps);
        assertThat(jdbc.queryForObject("SELECT recruitment_closure_id FROM work_schedule WHERE id=?",Long.class,schedule)).isNull();
        if(status.equals("CLOSED"))assertThat(count("SELECT COUNT(*) FROM recruitment_closure")).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"CONFIRMED","EARLY_ENDED","COMPLETED"})
    void occupyingAssignmentRejectsRemovalAndPreservesEveryRow(String kind) throws Exception {
        long assignment=select(application,schedule);
        if(kind.equals("EARLY_ENDED")){now.set(start.plusSeconds(7200));var result=owner.post("/api/work-assignments/"+assignment+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","OTHER")),owner.csrf());assertThat(result.statusCode()).isEqualTo(200);}
        if(kind.equals("COMPLETED")){now.set(start.plusSeconds(9*3600));assertThat(owner.post("/api/work-assignments/"+assignment+"/completion","application/json","",owner.csrf()).statusCode()).isEqualTo(200);}
        var saved=snapshot();error(remove(owner,1),409,"SCHEDULE_ALREADY_CONFIRMED");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void repeatedRemovalReturnsFirstResultDespiteOldVersionOrPassedStart() throws Exception {
        var first=remove(owner,1);success(first,1);var saved=snapshot();now.set(start.plusSeconds(86400));
        var repeated=remove(owner,999);success(repeated,1);sameBody(first,repeated);assertThat(snapshot()).isEqualTo(saved);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isEqualTo(1);
    }

    @Test void legacyRemovedWithoutTimestampKeepsNullAndDoesNotEmitNotice() throws Exception {
        jdbc.update("UPDATE work_schedule SET status='REMOVED',cancelled_at=NULL WHERE id=?",schedule);var saved=snapshot();var result=remove(owner,1);success(result,1);
        assertThat(JsonPath.<Object>read(result.body(),"$.cancelledAt")).isNull();assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void changedConditionsRequireLatestVersionAndDoNotLoseRevisionHistory() throws Exception {
        var result=owner.put(schedulePath(),"application/json",json(updateBody()),owner.csrf());assertThat(result.statusCode()).as(result.body()).isEqualTo(200);var saved=snapshot();
        error(remove(owner,1),409,"SCHEDULE_VERSION_CONFLICT");assertThat(snapshot()).isEqualTo(saved);var revisions=jdbc.queryForList("SELECT * FROM work_schedule_revision ORDER BY id");
        success(remove(owner,2),2);assertThat(jdbc.queryForList("SELECT * FROM work_schedule_revision ORDER BY id")).isEqualTo(revisions);
    }

    @ParameterizedTest @ValueSource(strings={"before","at","after"})
    void originalStartBoundaryIsStrictAndUsesUntruncatedServerTime(String point) throws Exception {
        now.set(point.equals("before")?start.minusNanos(1):point.equals("at")?start:start.plusNanos(1));var saved=snapshot();var result=remove(owner,1);
        if(point.equals("before"))success(result,1);else{error(result,409,"SCHEDULE_ALREADY_STARTED");assertThat(snapshot()).isEqualTo(saved);}
    }

    @ParameterizedTest @ValueSource(strings={"missing","unknown"})
    void unavailableStoredTimeZoneIsNotSilentlyRepaired(String invalid) throws Exception {
        jdbc.update("UPDATE job_posting SET time_zone=? WHERE id=?",invalid.equals("missing")?null:"Unknown/Zone",posting);var saved=snapshot();error(remove(owner,1),409,"TIME_ZONE_UNAVAILABLE");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"gap","overlap"})
    void ambiguousOrNonexistentDstStartIsRejected(String invalid) throws Exception {
        LocalDateTime local=LocalDateTime.parse(invalid.equals("gap")?"2026-03-08T02:30:00":"2026-11-01T01:30:00");
        jdbc.update("UPDATE job_posting SET time_zone='America/New_York' WHERE id=?",posting);jdbc.update("UPDATE work_schedule SET work_date=?,planned_start_at=?,planned_end_at=? WHERE id=?",local.toLocalDate(),local,local.plusHours(3),schedule);now.set(Instant.parse("2026-01-01T00:00:00Z"));
        var saved=snapshot();error(remove(owner,1),409,"SCHEDULE_START_TIME_UNAVAILABLE");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missing","zero","string"})
    void invalidVersionCannotChangeStateOrNotify(String invalid) throws Exception {
        var body=new java.util.LinkedHashMap<String,Object>();if(!invalid.equals("missing"))body.put("expectedTermsVersion",invalid.equals("zero")?0:"1");var saved=snapshot();
        error(owner.post(path(),"application/json",json(body),owner.csrf()),400,invalid.equals("string")?"INVALID_REQUEST_BODY":"INVALID_WORK_SCHEDULE");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void csrfRolesOwnershipAndScheduleScopePreventRemoval() throws Exception {
        var saved=snapshot();assertThat(owner.post(path(),"application/json",body(1),null).statusCode()).isEqualTo(403);assertThat(remove(workerClient,1).statusCode()).isEqualTo(403);
        error(remove(login(account(MemberRole.EMPLOYER)),1),404,"JOB_POSTING_NOT_FOUND");var anonymous=new FarmAuthClient(port);clients.add(anonymous);assertThat(remove(anonymous,1).statusCode()).isEqualTo(401);
        error(owner.post("/api/job-postings/"+posting+"/schedules/"+(schedule+1000000)+"/cancel","application/json",body(1),owner.csrf()),404,"WORK_SCHEDULE_NOT_FOUND");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void emptyScheduleCanBeRemovedWithoutInventingWorkOrClosureHistory() throws Exception {
        long target=createSchedule(date().plusDays(1));var original=history();var result=owner.post("/api/job-postings/"+posting+"/schedules/"+target+"/cancel","application/json",body(1),owner.csrf());success(result,1);assertThat(history()).isEqualTo(original);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isZero();
    }

    @Test void removedScheduleBlocksNewApplicationsSelectionsAndEditsWithoutTouchingOldRows() throws Exception {
        success(remove(owner,1),1);var saved=snapshot();
        var applicant=login(account(MemberRole.WORKER));var applied=applicant.post(applyPath(),"application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",schedule,"termsVersion",1)))),applicant.csrf(),Map.of("Idempotency-Key",key()));error(applied,409,"RECRUITMENT_CANCELLED");
        error(selection(owner,owner.csrf()),409,"SELECTION_NOT_ALLOWED");error(owner.put(schedulePath(),"application/json",json(updateBody()),owner.csrf()),409,"SCHEDULE_NOT_EDITABLE");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void failureAfterRealPendingNoticeRollsBackRemovalTimestampAndNotification() throws Exception {
        var target=AopTestUtils.<NotificationWriter>getUltimateTargetObject(notifications);assertThat(mockingDetails(target).isSpy()).isTrue();var saved=snapshot();var reached=new AtomicBoolean();
        doAnswer(invocation->{invocation.callRealMethod();entities.flush();assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE id=? AND status='REMOVED' AND cancelled_at IS NOT NULL",schedule)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED' AND application_id=?",application)).isEqualTo(1);reached.set(true);throw new DataIntegrityViolationException("test-only failure after cancellation notice");
        }).when(target).cancelledSchedule(schedule,1);
        error(remove(owner,1),409,"SCHEDULE_CANCEL_CONFLICT");assertThat(reached).isTrue();assertThat(snapshot()).isEqualTo(saved);
        org.mockito.Mockito.reset(target);success(remove(owner,1),1);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isEqualTo(1);
    }

    @Test @Timeout(45) void concurrentRemovalReturnsSameTimestampAndOneNotification() throws Exception {
        var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.post(path(),"application/json",body(1),c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.post(path(),"application/json",body(1),c2);});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var first=a.get(20,TimeUnit.SECONDS);var second=b.get(20,TimeUnit.SECONDS);success(first,1);success(second,1);sameBody(first,second);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isEqualTo(1);}
            finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @Test @Timeout(45) void concurrentSelectionAndRemovalCannotRemoveNewConfirmedWork() throws Exception {
        var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.post(path(),"application/json",body(1),c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return selection(other,c2);});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var removed=a.get(20,TimeUnit.SECONDS);var selected=b.get(20,TimeUnit.SECONDS);
                if(selected.statusCode()==201){error(removed,409,"SCHEDULE_ALREADY_CONFIRMED");assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE id=? AND status='OPEN' AND cancelled_at IS NULL",schedule)).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM work_assignment")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isZero();}
                else{success(removed,1);error(selected,409,"SELECTION_NOT_ALLOWED");assertThat(count("SELECT COUNT(*) FROM work_assignment")).isZero();assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='PENDING'",application)).isEqualTo(1);}
            }finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    private LocalDate date(){return start.atOffset(ZoneOffset.ofHours(9)).toLocalDate();}
    private String schedulePath(){return "/api/job-postings/"+posting+"/schedules/"+schedule;}
    private String path(){return schedulePath()+"/cancel";}
    private static String body(int version){return json(Map.of("expectedTermsVersion",version));}
    private static String key(){return UUID.randomUUID().toString();}
    private HttpResponse<String> remove(FarmAuthClient client,int version)throws Exception{return client.post(path(),"application/json",body(version),client.csrf());}
    private String applyPath(){return "/api/job-postings/"+posting+"/applications";}
    private HttpResponse<String> applyResponse(FarmAuthClient client,long s,String key)throws Exception{return client.post(applyPath(),"application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),client.csrf(),Map.of("Idempotency-Key",key));}
    private HttpResponse<String> selection(FarmAuthClient client,FarmAuthClient.CsrfHeader csrf)throws Exception{return client.post(schedulePath()+"/applications/"+application+"/selection","application/json",json(Map.of("termsVersion",1)),csrf);}
    private Map<String,Object> updateBody(){var day=date().plusDays(1);return Map.of("expectedTermsVersion",1,"workDate",day.toString(),"plannedStartAt",day.atTime(9,0).toString(),"plannedEndAt",day.atTime(18,0).toString());}
    private void closeRecruitment()throws Exception{String root=schedulePath()+"/recruitment-close";var preview=owner.get(root+"/preview");assertThat(preview.statusCode()).isEqualTo(200);var result=owner.post(root,"application/json",json(Map.of("expectedTargetsVersion",JsonPath.<String>read(preview.body(),"$.targetsVersion"))),owner.csrf(),Map.of("Idempotency-Key",key()));assertThat(result.statusCode()).as(result.body()).isEqualTo(200);}
    private Map<String,Object> stableSchedule(){var m=new java.util.LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM work_schedule WHERE id=?",schedule));m.remove("status");m.remove("cancelled_at");m.remove("recruitment_closure_id");m.remove("updated_at");return m;}
    private List<Object> history(){return List.of(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"),jdbc.queryForList("SELECT * FROM recruitment_closure ORDER BY id"),jdbc.queryForList("SELECT * FROM recruitment_close_receipt ORDER BY id"),jdbc.queryForList("SELECT * FROM work_schedule_revision ORDER BY id"));}
    private List<Object> snapshot(){return List.of(history(),jdbc.queryForList("SELECT * FROM work_schedule ORDER BY id"),jdbc.queryForList("SELECT * FROM application ORDER BY id"),jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id"),jdbc.queryForList("SELECT * FROM application_receipt ORDER BY id"));}
    private static void success(HttpResponse<String> result,int version){assertThat(result.statusCode()).as(result.body()).isEqualTo(200);assertThat(JsonPath.<String>read(result.body(),"$.status")).isEqualTo("REMOVED");assertThat(number(result,"$.termsVersion")).isEqualTo(version);}
    private Member account(MemberRole role){return members.saveAndFlush(new Member("schedule-cancel-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"일정 수정 통합 계정",role));}
    private FarmAuthClient login(Member member)throws Exception{
        var client=new FarmAuthClient(port);clients.add(client);assertThat(client.login(member.getLoginId(),PASSWORD,client.csrf()).statusCode()).isEqualTo(204);return client;
    }
    private long createSchedule(LocalDate date){return insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,status,terms_version) VALUES (?,?,?,?,'OPEN',1)",posting,date,date.atTime(8,0),date.atTime(17,0));}
    private long apply(FarmAuthClient client,long s)throws Exception{var response=applyResponse(client,s,key());assertThat(response.statusCode()).as(response.body()).isEqualTo(201);return number(response,"$.applications[0].applicationId");}
    private long select(long app,long s)throws Exception {
        var response=owner.post("/api/job-postings/"+posting+"/schedules/"+s+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",1)),owner.csrf());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);return number(response,"$.assignmentId");
    }
    private long[] applyAndSelect(FarmAuthClient client,long s)throws Exception{long app=apply(client,s);return new long[]{app,select(app,s)};}
    private long insert(String sql,Object...args){var keys=new GeneratedKeyHolder();jdbc.update(connection->{var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);return statement;},keys);return java.util.Objects.requireNonNull(keys.getKey()).longValue();}
    private static String cancellation(long id){return "/api/work-assignments/"+id+"/cancellation";}
    private static String weather(String detail){return json(Map.of("reasonCode","WEATHER","weatherReasonCode","WIND","reasonDetail",detail));}
    private HttpResponse<String> cancel(FarmAuthClient c,long id,String body)throws Exception{return c.post(cancellation(id),"application/json",body,c.csrf());}
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    private static void sameBody(HttpResponse<String> a,HttpResponse<String> b){assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));}
    private static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(JsonPath.<String>read(r.body(),"$.code")).isEqualTo(code);}
}
