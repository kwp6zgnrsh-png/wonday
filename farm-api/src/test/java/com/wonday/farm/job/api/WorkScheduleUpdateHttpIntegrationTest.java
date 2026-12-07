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

// 실제 HTTP·Security·전용 MySQL로 일정 조건과 지원/약정/마감의 보존을 검증한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+WorkScheduleUpdateHttpIntegrationTest.TOKEN)
class WorkScheduleUpdateHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="schedule-update-integration-only-token";
    private static final String PASSWORD="schedule-update-integration-only";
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
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'일정 수정 통합 공고','지원 약정 마감 보존',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        workerClient=login(worker);application=apply(workerClient,schedule);
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}





    @Test void changedDateTimeAndBreakStoreBaselineAndRevisionWithoutRewritingApplications() throws Exception {
        long other=createSchedule(date().plusDays(2));var otherRow=jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",other);
        var apps=jdbc.queryForList("SELECT * FROM application ORDER BY id");var postings=jdbc.queryForList("SELECT * FROM job_posting ORDER BY id");var history=workHistory();
        now.set(now.get().plusNanos(123456789));var result=update(owner,payload(1,1));success(result,2);
        assertThat(number(result,"$.workScheduleId")).isEqualTo(schedule);assertThat(JsonPath.<String>read(result.body(),"$.workDate")).isEqualTo(date().plusDays(1).toString());
        LocalDateTime storedStart=jdbc.queryForObject("SELECT planned_start_at FROM work_schedule WHERE id=?",LocalDateTime.class,schedule);
        assertThat(storedStart).isEqualTo(date().plusDays(1).atTime(9,0,0,123456000));
        LocalDateTime storedBreak=jdbc.queryForObject("SELECT break_end_at FROM work_schedule WHERE id=?",LocalDateTime.class,schedule);assertThat(storedBreak).isEqualTo(date().plusDays(1).atTime(13,0,0,123456000));
        assertThat(count("SELECT COUNT(*) FROM work_schedule_revision WHERE work_schedule_id=?",schedule)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM work_schedule_revision WHERE work_schedule_id=? AND terms_version=1 AND revision_type='BASELINE' AND actor_id IS NULL AND planned_start_at=?",schedule,date().atTime(8,0))).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM work_schedule_revision WHERE work_schedule_id=? AND terms_version=2 AND revision_type='UPDATED' AND actor_id=? AND work_date=? AND planned_start_at=? AND time_zone='Asia/Seoul'",schedule,employer.getId(),date().plusDays(1),storedStart)).isEqualTo(1);
        LocalDateTime recorded=jdbc.queryForObject("SELECT recorded_at_utc FROM work_schedule_revision WHERE work_schedule_id=? AND terms_version=2",LocalDateTime.class,schedule);assertThat(recorded).isEqualTo(LocalDateTime.ofInstant(now.get(),ZoneOffset.UTC).withNano(123456000));
        assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(apps);assertThat(jdbc.queryForList("SELECT * FROM job_posting ORDER BY id")).isEqualTo(postings);assertThat(workHistory()).isEqualTo(history);assertThat(jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",other)).isEqualTo(otherRow);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE application_id=? AND kind='TERMS_CHANGED' AND event_key=?",application,"terms:"+schedule+":2:"+application)).isEqualTo(1);
    }

    @Test void cancelledAgreementAndInsuranceHistoryKeepOriginalConditionsAfterUpdateAndReentry() throws Exception {
        long assignment=select(application,schedule);assertThat(cancel(owner,assignment,weather("일정 변경 전 취소")).statusCode()).isEqualTo(200);var history=workHistory();
        success(update(owner,payload(1,1)),2);assertThat(workHistory()).isEqualTo(history);
        var stale=workerClient.post(applyPath(),"application/json",applyBody(1),workerClient.csrf(),Map.of("Idempotency-Key",key()));error(stale,409,"SCHEDULE_TERMS_CHANGED");
        var applied=workerClient.post(applyPath(),"application/json",applyBody(2),workerClient.csrf(),Map.of("Idempotency-Key",key()));assertThat(applied.statusCode()).as(applied.body()).isEqualTo(201);long second=number(applied,"$.applications[0].applicationId");
        assertThat(number(applied,"$.applications[0].applicationRound")).isEqualTo(2);var selected=selection(owner,second,2,owner.csrf());assertThat(selected.statusCode()).as(selected.body()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=? AND agreed_terms_version=2 AND agreed_start_at=?",second,date().plusDays(1).atTime(9,0,0,123456000))).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment WHERE id=?",assignment)).isEqualTo(history.get(0));
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=0 AND applied_terms_version=1",application)).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"CONFIRMED","EARLY_ENDED","COMPLETED"})
    void occupyingAssignmentsRejectScheduleEditWithoutChangingAnyHistory(String state) throws Exception {
        long assignment=select(application,schedule);
        if(state.equals("EARLY_ENDED")){now.set(start.plusSeconds(7200));var ended=owner.post("/api/work-assignments/"+assignment+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","OTHER")),owner.csrf());assertThat(ended.statusCode()).isEqualTo(200);}
        if(state.equals("COMPLETED")){now.set(start.plusSeconds(9*3600));assertThat(owner.post("/api/work-assignments/"+assignment+"/completion","application/json","",owner.csrf()).statusCode()).isEqualTo(200);}
        var saved=snapshot();error(update(owner,payload(1,1)),409,"SCHEDULE_ALREADY_CONFIRMED");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"OPEN","PAUSED","CLOSED"})
    void recruitmentStateAndRealClosureRemainUnchangedByScheduleEdit(String status) throws Exception {
        if(status.equals("CLOSED"))closeRecruitment();else jdbc.update("UPDATE work_schedule SET status=? WHERE id=?",status,schedule);
        var apps=jdbc.queryForList("SELECT * FROM application ORDER BY id");var closure=closureHistory();Long closureId=jdbc.queryForObject("SELECT recruitment_closure_id FROM work_schedule WHERE id=?",Long.class,schedule);
        success(update(owner,payload(1,1)),2);assertThat(jdbc.queryForObject("SELECT status FROM work_schedule WHERE id=?",String.class,schedule)).isEqualTo(status);
        assertThat(jdbc.queryForObject("SELECT recruitment_closure_id FROM work_schedule WHERE id=?",Long.class,schedule)).isEqualTo(closureId);assertThat(closureHistory()).isEqualTo(closure);assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(apps);
    }

    @Test void duplicateWorkDateRejectsBeforeRevisionsOrNotificationsAndCanBeCorrected() throws Exception {
        createSchedule(date().plusDays(1));var saved=snapshot();error(update(owner,payload(1,1)),400,"DUPLICATE_WORK_DATE");assertThat(snapshot()).isEqualTo(saved);
        success(update(owner,payload(1,2)),2);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isEqualTo(2);
    }

    @Test void repeatedEditsPreserveBaselineAndPreviousRevision() throws Exception {
        success(update(owner,payload(1,1)),2);var old=jdbc.queryForList("SELECT * FROM work_schedule_revision ORDER BY id");
        success(update(owner,payload(2,2)),3);assertThat(jdbc.queryForList("SELECT * FROM work_schedule_revision WHERE terms_version<=2 ORDER BY id")).isEqualTo(old);
        assertThat(count("SELECT COUNT(*) FROM work_schedule_revision WHERE revision_type='BASELINE'")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isEqualTo(3);
    }

    @Test void currentVersionSameConditionsAreNoopAndRemovingBreakIsRealChange() throws Exception {
        success(update(owner,payload(1,1)),2);var saved=snapshot();success(update(owner,payload(2,1)),2);assertThat(snapshot()).isEqualTo(saved);
        var noBreak=payload(2,1);noBreak.remove("breakStartAt");noBreak.remove("breakEndAt");success(update(owner,noBreak),3);
        assertThat(jdbc.queryForObject("SELECT break_start_at FROM work_schedule WHERE id=?",LocalDateTime.class,schedule)).isNull();assertThat(jdbc.queryForObject("SELECT break_end_at FROM work_schedule WHERE id=?",LocalDateTime.class,schedule)).isNull();
    }

    @ParameterizedTest @ValueSource(strings={"same","different"})
    void staleVersionRejectsEvenIfRequestedContentIsAlreadyCurrent(String content) throws Exception {
        success(update(owner,payload(1,1)),2);var saved=snapshot();error(update(owner,payload(1,content.equals("same")?1:2)),409,"SCHEDULE_VERSION_CONFLICT");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"at","after"})
    void originalStartMustStillBeFuture(String moment) throws Exception {
        now.set(moment.equals("at")?start:start.plusNanos(1));var saved=snapshot();error(update(owner,payload(1,1)),409,"WORK_ALREADY_STARTED");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"past","at"})
    void replacementStartMustBeStrictlyAfterServerNow(String moment) throws Exception {
        var request=payload(1,0);request.put("plannedStartAt",date().atTime(moment.equals("past")?6:7,0).toString());var saved=snapshot();
        error(update(owner,request),409,"SCHEDULE_START_NOT_FUTURE");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missingBreakEnd","reverseBreak","outsideBreak","reverseWork","dateMismatch","nanoseconds"})
    void invalidWorkAndBreakConditionsCannotChangeSchedule(String invalid) throws Exception {
        var request=payload(1,1);String code;
        switch(invalid){case "missingBreakEnd" -> {request.remove("breakEndAt");code="INVALID_BREAK_TIME";}
            case "reverseBreak" -> {request.put("breakEndAt",date().plusDays(1).atTime(11,0).toString());code="INVALID_BREAK_TIME";}
            case "outsideBreak" -> {request.put("breakStartAt",date().plusDays(1).atTime(8,0).toString());code="INVALID_BREAK_TIME";}
            case "reverseWork" -> {request.put("plannedEndAt",date().plusDays(1).atTime(8,0).toString());code="INVALID_WORK_TIME";}
            case "dateMismatch" -> {request.put("workDate",date().plusDays(2).toString());code="INVALID_WORK_TIME";}
            case "nanoseconds" -> {request.put("plannedStartAt",date().plusDays(1).atTime(9,0,0,123456789).toString());code="INVALID_LOCAL_TIME";}
            default -> throw new AssertionError(invalid);}
        var saved=snapshot();error(update(owner,request),400,code);assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missingVersion","zeroVersion","stringVersion"})
    void invalidVersionRepresentationIsRejected(String invalid) throws Exception {
        var request=payload(1,1);if(invalid.equals("missingVersion"))request.remove("expectedTermsVersion");else request.put("expectedTermsVersion",invalid.equals("zeroVersion")?0:"1");
        var saved=snapshot();error(update(owner,request),400,invalid.equals("stringVersion")?"INVALID_REQUEST_BODY":"INVALID_WORK_SCHEDULE");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void removedStateAndExhaustedVersionCannotBeEdited() throws Exception {
        jdbc.update("UPDATE work_schedule SET status='REMOVED' WHERE id=?",schedule);var saved=snapshot();error(update(owner,payload(1,1)),409,"SCHEDULE_NOT_EDITABLE");assertThat(snapshot()).isEqualTo(saved);
        jdbc.update("UPDATE work_schedule SET status='OPEN',terms_version=? WHERE id=?",Integer.MAX_VALUE,schedule);saved=snapshot();error(update(owner,payload(Integer.MAX_VALUE,1)),409,"SCHEDULE_VERSION_EXHAUSTED");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void pendingWorkerMustConfirmUpdatedConditionsBeforeSelection() throws Exception {
        var originalApp=jdbc.queryForList("SELECT * FROM application WHERE id=?",application);success(update(owner,payload(1,1)),2);
        error(selection(owner,application,1,owner.csrf()),409,"TERMS_VERSION_CONFLICT");error(selection(owner,application,2,owner.csrf()),409,"CONDITION_RECONFIRMATION_REQUIRED");
        var confirmed=workerClient.post("/api/me/applications/"+application+"/condition-confirmation","application/json",json(Map.of("termsVersion",2)),workerClient.csrf());assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(200);
        assertThat(JsonPath.<Boolean>read(confirmed.body(),"$.conditionConfirmation.latestTermsConfirmed")).isTrue();
        var selected=selection(owner,application,2,owner.csrf());assertThat(selected.statusCode()).as(selected.body()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=? AND agreed_terms_version=2 AND agreed_start_at=?",application,date().plusDays(1).atTime(9,0,0,123456000))).isEqualTo(1);
        assertThat(count("SELECT applied_terms_version FROM application WHERE id=?",application)).isEqualTo(1);assertThat(originalApp).hasSize(1);
    }

    @Test void csrfRoleOwnershipAndScheduleScopePreventWrites() throws Exception {
        String body=json(payload(1,1));var saved=snapshot();assertThat(owner.put(path(),"application/json",body,null).statusCode()).isEqualTo(403);
        assertThat(update(workerClient,payload(1,1)).statusCode()).isEqualTo(403);error(update(login(account(MemberRole.EMPLOYER)),payload(1,1)),404,"JOB_POSTING_NOT_FOUND");
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);assertThat(update(anonymous,payload(1,1)).statusCode()).isEqualTo(401);
        error(owner.put("/api/job-postings/"+posting+"/schedules/"+(schedule+1000000),"application/json",body,owner.csrf()),404,"WORK_SCHEDULE_NOT_FOUND");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void notificationFailureAfterRealWritesRollsBackScheduleRevisionsAndNotification() throws Exception {
        var target=AopTestUtils.<NotificationWriter>getUltimateTargetObject(notifications);assertThat(mockingDetails(target).isSpy()).isTrue();var reached=new AtomicBoolean();var saved=snapshot();
        doAnswer(invocation->{invocation.callRealMethod();entities.flush();assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",schedule)).isEqualTo(2);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isEqualTo(2);
            assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE application_id=? AND kind='TERMS_CHANGED'",application)).isEqualTo(1);reached.set(true);throw new DataIntegrityViolationException("test-only failure after actual terms notification");
        }).when(target).changed(schedule,2);
        error(update(owner,payload(1,1)),409,"SCHEDULE_UPDATE_CONFLICT");assertThat(reached).isTrue();assertThat(snapshot()).isEqualTo(saved);
        org.mockito.Mockito.reset(target);success(update(owner,payload(1,1)),2);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isEqualTo(2);
    }

    @Test @Timeout(45) void concurrentSameVersionUpdatesProduceOneRevisionAndOneConflict() throws Exception {
        var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.put(path(),"application/json",json(payload(1,1)),c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.put(path(),"application/json",json(payload(1,2)),c2);});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var ra=a.get(20,TimeUnit.SECONDS);var rb=b.get(20,TimeUnit.SECONDS);assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(200,409);error(ra.statusCode()==409?ra:rb,409,"SCHEDULE_VERSION_CONFLICT");
                assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",schedule)).isEqualTo(2);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isEqualTo(2);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='TERMS_CHANGED' AND application_id=?",application)).isEqualTo(1);
            }finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @Test @Timeout(45) void concurrentSelectionAndUpdateNeverRewriteAnExistingAgreement() throws Exception {
        var selector=login(employer);var c1=owner.csrf();var c2=selector.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.put(path(),"application/json",json(payload(1,1)),c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return selection(selector,application,1,c2);});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var updated=a.get(20,TimeUnit.SECONDS);var selected=b.get(20,TimeUnit.SECONDS);
                if(selected.statusCode()==201){error(updated,409,"SCHEDULE_ALREADY_CONFIRMED");assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",schedule)).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isZero();assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=? AND agreed_terms_version=1 AND agreed_start_at=?",application,date().atTime(8,0))).isEqualTo(1);}
                else{success(updated,2);error(selected,409,"TERMS_VERSION_CONFLICT");assertThat(count("SELECT COUNT(*) FROM work_assignment")).isZero();assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='PENDING' AND applied_terms_version=1",application)).isEqualTo(1);}
            }finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    private LocalDate date(){return start.atOffset(ZoneOffset.ofHours(9)).toLocalDate();}
    private Map<String,Object> payload(int version,int days){var day=date().plusDays(days);var m=new java.util.LinkedHashMap<String,Object>();m.put("expectedTermsVersion",version);m.put("workDate",day.toString());m.put("plannedStartAt",day.atTime(9,0,0,123456000).toString());m.put("plannedEndAt",day.atTime(18,0,0,654321000).toString());m.put("breakStartAt",day.atTime(12,0,0,123456000).toString());m.put("breakEndAt",day.atTime(13,0,0,123456000).toString());return m;}
    private String path(){return "/api/job-postings/"+posting+"/schedules/"+schedule;}
    private HttpResponse<String> update(FarmAuthClient client,Map<String,Object> payload)throws Exception{return client.put(path(),"application/json",json(payload),client.csrf());}
    private String applyPath(){return "/api/job-postings/"+posting+"/applications";}
    private String applyBody(int version){return json(Map.of("schedules",List.of(Map.of("workScheduleId",schedule,"termsVersion",version))));}
    private static String key(){return UUID.randomUUID().toString();}
    private HttpResponse<String> applyResponse(FarmAuthClient client,long s,String key)throws Exception{return client.post(applyPath(),"application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),client.csrf(),Map.of("Idempotency-Key",key));}
    private HttpResponse<String> selection(FarmAuthClient client,long app,int v,FarmAuthClient.CsrfHeader csrf)throws Exception{return client.post("/api/job-postings/"+posting+"/schedules/"+schedule+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",v)),csrf);}
    private void closeRecruitment()throws Exception{String root=path()+"/recruitment-close";var preview=owner.get(root+"/preview");assertThat(preview.statusCode()).isEqualTo(200);var closed=owner.post(root,"application/json",json(Map.of("expectedTargetsVersion",JsonPath.<String>read(preview.body(),"$.targetsVersion"))),owner.csrf(),Map.of("Idempotency-Key",key()));assertThat(closed.statusCode()).as(closed.body()).isEqualTo(200);}
    private static void success(HttpResponse<String> result,int version){assertThat(result.statusCode()).as(result.body()).isEqualTo(200);assertThat(number(result,"$.termsVersion")).isEqualTo(version);}
    private List<Object> workHistory(){return List.of(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"));}
    private List<Object> closureHistory(){return List.of(jdbc.queryForList("SELECT * FROM recruitment_closure ORDER BY id"),jdbc.queryForList("SELECT * FROM recruitment_close_receipt ORDER BY id"));}
    private List<Object> snapshot(){var saved=new ArrayList<Object>();for(String table:List.of("job_posting","work_schedule","work_schedule_revision","application","work_assignment","work_change","work_change_version","insurance_change_stream","recruitment_closure","recruitment_close_receipt","farm_notification","application_condition_acknowledgement"))saved.add(jdbc.queryForList("SELECT * FROM "+table+" ORDER BY "+(table.equals("insurance_change_stream")?"worker_id":"id")));return saved;}
    private Member account(MemberRole role){return members.saveAndFlush(new Member("schedule-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"일정 수정 통합 계정",role));}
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
