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

// 실제 HTTP·Security·전용 MySQL로 작업군의 전체 일정 버전과 과거 이력 보존을 검증한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+WorkGroupUpdateHttpIntegrationTest.TOKEN)
class WorkGroupUpdateHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="work-group-update-integration-only-token";
    private static final String PASSWORD="work-group-update-integration-only";
    private static final String ORIGINAL="OPEN_FIELD_HARVEST";
    private static final String NEXT="FACILITY_HARVEST";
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
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'작업군 수정 통합 공고','전체 일정 버전과 이력 보존',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        workerClient=login(worker);application=apply(workerClient,schedule);
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}






    @Test void mixedRecruitmentStatesUpdateOnlyActiveVersionsAndPreserveApplicationsClosuresAndRemovedBaseline() throws Exception {
        long paused=createSchedule(date().plusDays(1));long pausedApp=apply(workerClient,paused);jdbc.update("UPDATE work_schedule SET status='PAUSED' WHERE id=?",paused);
        long closed=createSchedule(date().plusDays(2));apply(workerClient,closed);closeRecruitment(closed);
        long removed=createSchedule(date().plusDays(3));long removedApp=apply(workerClient,removed);remove(removed);
        var expected=expected();var apps=jdbc.queryForList("SELECT * FROM application ORDER BY id");var closure=closureHistory();var history=workHistory();var conditions=stableSchedules();var originalPosting=stablePosting();var removedRow=jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",removed);
        now.set(now.get().plusNanos(123456789));var result=update(owner,NEXT,expected);success(result,true);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(JsonPath.<List<Number>>read(result.body(),"$.schedules[*].workScheduleId").stream().map(Number::longValue).toList()).containsExactly(schedule,paused,closed,removed);
        assertThat(JsonPath.<List<Boolean>>read(result.body(),"$.schedules[*].changed")).containsExactly(true,true,true,false);
        assertThat(JsonPath.<List<Number>>read(result.body(),"$.schedules[*].termsVersion").stream().map(Number::intValue).toList()).containsExactly(2,2,2,1);
        assertThat(stableSchedules()).isEqualTo(conditions);assertThat(stablePosting()).isEqualTo(originalPosting);assertThat(jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",removed)).isEqualTo(removedRow);
        assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(apps);assertThat(closureHistory()).isEqualTo(closure);assertThat(workHistory()).isEqualTo(history);
        assertThat(count("SELECT COUNT(*) FROM work_schedule_revision WHERE revision_type='BASELINE' AND work_group_id=? AND actor_id IS NULL",ORIGINAL)).isEqualTo(4);
        assertThat(count("SELECT COUNT(*) FROM work_schedule_revision WHERE revision_type='UPDATED' AND work_group_id=? AND actor_id=? AND terms_version=2",NEXT,employer.getId())).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM work_schedule_revision WHERE work_schedule_id=? AND terms_version=1 AND work_group_id=?",removed,ORIGINAL)).isEqualTo(1);
        LocalDateTime recorded=jdbc.queryForObject("SELECT recorded_at_utc FROM work_schedule_revision WHERE work_schedule_id=? AND terms_version=2",LocalDateTime.class,schedule);assertThat(recorded).isEqualTo(LocalDateTime.ofInstant(now.get(),ZoneOffset.UTC).withNano(123456000));
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='TERMS_CHANGED' AND application_id IN (?,?)",application,pausedApp)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='TERMS_CHANGED' AND application_id=?",removedApp)).isZero();
    }

    @Test void cancellationAfterPreviewIsAcceptedWithoutChangingRemovedVersion() throws Exception {
        long second=createSchedule(date().plusDays(1));apply(workerClient,second);var before=expected();remove(second);
        var result=update(owner,NEXT,before);success(result,true);assertThat(JsonPath.<List<Boolean>>read(result.body(),"$.schedules[*].changed")).containsExactly(true,false);
        assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",second)).isEqualTo(1);assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",schedule)).isEqualTo(2);
    }

    @ParameterizedTest @ValueSource(strings={"CONFIRMED","EARLY_ENDED","COMPLETED"})
    void anyOccupyingAssignmentRejectsWholePostingChange(String status) throws Exception {
        createSchedule(date().plusDays(1));long assignment=select(application,schedule);
        if(status.equals("EARLY_ENDED")){now.set(start.plusSeconds(7200));var r=owner.post("/api/work-assignments/"+assignment+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","OTHER")),owner.csrf());assertThat(r.statusCode()).isEqualTo(200);}
        if(status.equals("COMPLETED")){now.set(start.plusSeconds(9*3600));assertThat(owner.post("/api/work-assignments/"+assignment+"/completion","application/json","",owner.csrf()).statusCode()).isEqualTo(200);}
        var saved=snapshot();error(update(owner,NEXT,expected()),409,"JOB_POSTING_ALREADY_CONFIRMED");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void cancelledAgreementKeepsOldGroupAndNewRoundGetsNewGroup() throws Exception {
        long assignment=select(application,schedule);assertThat(cancel(owner,assignment,weather("작업군 변경 전 취소")).statusCode()).isEqualTo(200);var original=workHistory();
        success(update(owner,NEXT,expected()),true);assertThat(workHistory()).isEqualTo(original);
        var applied=workerClient.post(applyPath(),"application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",schedule,"termsVersion",2)))),workerClient.csrf(),Map.of("Idempotency-Key",key()));assertThat(applied.statusCode()).as(applied.body()).isEqualTo(201);long second=number(applied,"$.applications[0].applicationId");
        var selected=selection(owner,second,2,owner.csrf());assertThat(selected.statusCode()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=? AND agreed_work_group_id=? AND agreed_terms_version=2",second,NEXT)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment WHERE id=?",assignment)).isEqualTo(original.get(0));
    }

    @ParameterizedTest @ValueSource(strings={"confirmed","started"})
    void currentGroupNoopDoesNotReapplyWriteRestrictionsOrCreateHistory(String restriction) throws Exception {
        if(restriction.equals("confirmed"))select(application,schedule);else now.set(start.plusSeconds(1));var saved=snapshot();var result=update(owner,ORIGINAL,expected());success(result,false);assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missingDate","extraDate","staleVersion","addedDate","removedDateVersion"})
    void completeVersionSetIsRequiredIncludingRemovedDates(String mutation) throws Exception {
        long second=createSchedule(date().plusDays(1));var versions=new ArrayList<Map<String,Object>>(expected());
        switch(mutation){case "missingDate" -> versions.remove(1);case "extraDate" -> versions.add(Map.of("workScheduleId",second+1000000,"termsVersion",1));
            case "staleVersion" -> jdbc.update("UPDATE work_schedule SET terms_version=2 WHERE id=?",second);
            case "addedDate" -> createSchedule(date().plusDays(2));
            case "removedDateVersion" -> {remove(second);versions.set(1,Map.of("workScheduleId",second,"termsVersion",2));}
            default -> throw new AssertionError(mutation);}
        var saved=snapshot();error(update(owner,NEXT,versions),409,"SCHEDULE_VERSION_CONFLICT");assertThat(snapshot()).isEqualTo(saved);
        error(update(owner,ORIGINAL,versions),409,"SCHEDULE_VERSION_CONFLICT");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void repeatedGroupChangesPreservePriorBaselinesAndReconfirmationRecords() throws Exception {
        success(update(owner,NEXT,expected()),true);var first=jdbc.queryForList("SELECT * FROM work_schedule_revision ORDER BY id");
        var confirmed=confirm(2);assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(200);var acknowledgements=jdbc.queryForList("SELECT * FROM application_condition_acknowledgement ORDER BY id");assertThat(acknowledgements).hasSize(1);
        success(update(owner,"FACILITY_TRANSPLANTING",expected()),true);assertThat(jdbc.queryForList("SELECT * FROM work_schedule_revision WHERE terms_version<=2 ORDER BY id")).isEqualTo(first);assertThat(jdbc.queryForList("SELECT * FROM application_condition_acknowledgement ORDER BY id")).isEqualTo(acknowledgements);
        assertThat(count("SELECT COUNT(*) FROM work_schedule_revision WHERE revision_type='BASELINE'")).isEqualTo(1);
        error(selection(owner,application,3,owner.csrf()),409,"CONDITION_RECONFIRMATION_REQUIRED");assertThat(confirm(3).statusCode()).isEqualTo(200);assertThat(selection(owner,application,3,owner.csrf()).statusCode()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=? AND agreed_terms_version=3 AND agreed_work_group_id='FACILITY_TRANSPLANTING'",application)).isEqualTo(1);assertThat(count("SELECT applied_terms_version FROM application WHERE id=?",application)).isEqualTo(1);
    }

    @Test void noActiveSchedulesRejectRealChangeButAllowSameGroupNoop() throws Exception {
        remove(schedule);var saved=snapshot();error(update(owner,NEXT,expected()),409,"WORK_GROUP_NOT_EDITABLE");assertThat(snapshot()).isEqualTo(saved);success(update(owner,ORIGINAL,expected()),false);assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"at","after"})
    void oneStartedTargetRejectsWholeBatchWithoutPartialVersions(String point) throws Exception {
        createSchedule(date().plusDays(1));now.set(point.equals("at")?start:start.plusSeconds(1));var saved=snapshot();error(update(owner,NEXT,expected()),409,"WORK_ALREADY_STARTED");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void removedPastDateDoesNotBlockFutureActiveDate() throws Exception {
        remove(schedule);long future=createSchedule(date().plusDays(1));now.set(start.plusSeconds(1));var result=update(owner,NEXT,expected());success(result,true);
        assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",schedule)).isEqualTo(1);assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",future)).isEqualTo(2);
    }

    @Test void exhaustedLaterScheduleRollsBackWholeRequestBeforeWrites() throws Exception {
        long second=createSchedule(date().plusDays(1));jdbc.update("UPDATE work_schedule SET terms_version=? WHERE id=?",Integer.MAX_VALUE,second);var saved=snapshot();error(update(owner,NEXT,expected()),409,"SCHEDULE_VERSION_EXHAUSTED");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missing","unknown"})
    void invalidStoredTimeZoneDoesNotGetAssumed(String invalid) throws Exception {
        jdbc.update("UPDATE job_posting SET time_zone=? WHERE id=?",invalid.equals("missing")?null:"Unknown/Zone",posting);var saved=snapshot();error(update(owner,NEXT,expected()),409,"TIME_ZONE_UNAVAILABLE");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"empty","duplicate","badGroup","numericGroup","zeroVersion","stringId"})
    void invalidBodyCannotPartiallyChangePostingOrDates(String invalid) throws Exception {
        var request=new java.util.LinkedHashMap<String,Object>();request.put("workGroupId",NEXT);request.put("expectedSchedules",expected());String code="INVALID_WORK_GROUP";
        switch(invalid){case "empty" -> request.put("expectedSchedules",List.of());case "duplicate" -> {var one=expected().get(0);request.put("expectedSchedules",List.of(one,one));code="INVALID_EXPECTED_SCHEDULES";}
            case "badGroup" -> request.put("workGroupId","UNKNOWN");case "numericGroup" -> {request.put("workGroupId",1);code="INVALID_REQUEST_BODY";}
            case "zeroVersion" -> request.put("expectedSchedules",List.of(Map.of("workScheduleId",schedule,"termsVersion",0)));
            case "stringId" -> {request.put("expectedSchedules",List.of(Map.of("workScheduleId",Long.toString(schedule),"termsVersion",1)));code="INVALID_REQUEST_BODY";}
            default -> throw new AssertionError(invalid);}
        var saved=snapshot();error(owner.put(path(),"application/json",json(request),owner.csrf()),400,code);assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void ownershipRoleCsrfAndMissingPostingRejectWithoutMutation() throws Exception {
        String body=body(NEXT,expected());var saved=snapshot();assertThat(owner.put(path(),"application/json",body,null).statusCode()).isEqualTo(403);assertThat(update(workerClient,NEXT,expected()).statusCode()).isEqualTo(403);
        error(update(login(account(MemberRole.EMPLOYER)),NEXT,expected()),404,"JOB_POSTING_NOT_FOUND");var anonymous=new FarmAuthClient(port);clients.add(anonymous);assertThat(update(anonymous,NEXT,expected()).statusCode()).isEqualTo(401);
        error(owner.put("/api/job-postings/"+(posting+1000000)+"/work-group","application/json",body,owner.csrf()),404,"JOB_POSTING_NOT_FOUND");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void failureAfterSecondRealNoticeRollsBackCommonGroupAllDatesAndBothNotifications() throws Exception {
        long second=createSchedule(date().plusDays(1));long secondApp=apply(workerClient,second);var saved=snapshot();var versions=expected();var reached=new AtomicBoolean();var target=AopTestUtils.<NotificationWriter>getUltimateTargetObject(notifications);assertThat(mockingDetails(target).isSpy()).isTrue();
        doAnswer(invocation->{invocation.callRealMethod();entities.flush();assertThat(jdbc.queryForObject("SELECT work_group_id FROM job_posting WHERE id=?",String.class,posting)).isEqualTo(NEXT);
            assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE job_posting_id=? AND terms_version=2",posting)).isEqualTo(2);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isEqualTo(4);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='TERMS_CHANGED' AND application_id IN (?,?)",application,secondApp)).isEqualTo(2);
            reached.set(true);throw new DataIntegrityViolationException("test-only failure after second group notice");
        }).when(target).changed(second,2);
        error(update(owner,NEXT,versions),409,"WORK_GROUP_UPDATE_CONFLICT");assertThat(reached).isTrue();assertThat(snapshot()).isEqualTo(saved);org.mockito.Mockito.reset(target);success(update(owner,NEXT,versions),true);
    }

    @Test @Timeout(45) void concurrentGroupChangesUseCompleteVersionSetAndHaveSingleWinner() throws Exception {
        createSchedule(date().plusDays(1));var versions=expected();var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.put(path(),"application/json",body(NEXT,versions),c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.put(path(),"application/json",body("FACILITY_TRANSPLANTING",versions),c2);});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var ra=a.get(20,TimeUnit.SECONDS);var rb=b.get(20,TimeUnit.SECONDS);assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(200,409);error(ra.statusCode()==409?ra:rb,409,"SCHEDULE_VERSION_CONFLICT");
                assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE terms_version=2")).isEqualTo(2);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isEqualTo(4);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='TERMS_CHANGED'")).isEqualTo(1);
            }finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @Test @Timeout(45) void selectionAndGroupChangeNeverOverwriteConfirmedAgreement() throws Exception {
        var versions=expected();var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.put(path(),"application/json",body(NEXT,versions),c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return selection(other,application,1,c2);});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var changed=a.get(20,TimeUnit.SECONDS);var selected=b.get(20,TimeUnit.SECONDS);
                if(selected.statusCode()==201){error(changed,409,"JOB_POSTING_ALREADY_CONFIRMED");assertThat(jdbc.queryForObject("SELECT work_group_id FROM job_posting WHERE id=?",String.class,posting)).isEqualTo(ORIGINAL);assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=? AND agreed_work_group_id=? AND agreed_terms_version=1",application,ORIGINAL)).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM work_schedule_revision")).isZero();}
                else{success(changed,true);error(selected,409,"TERMS_VERSION_CONFLICT");assertThat(count("SELECT COUNT(*) FROM work_assignment")).isZero();assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='PENDING' AND applied_terms_version=1",application)).isEqualTo(1);}
            }finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    private LocalDate date(){return start.atOffset(ZoneOffset.ofHours(9)).toLocalDate();}
    private String path(){return "/api/job-postings/"+posting+"/work-group";}
    private List<Map<String,Object>> expected(){return jdbc.query("SELECT id,terms_version FROM work_schedule WHERE job_posting_id=? ORDER BY id",(r,n)->Map.<String,Object>of("workScheduleId",r.getLong(1),"termsVersion",r.getInt(2)),posting);}
    private static String body(String group,List<Map<String,Object>> versions){return json(Map.of("workGroupId",group,"expectedSchedules",versions));}
    private HttpResponse<String> update(FarmAuthClient client,String group,List<Map<String,Object>> versions)throws Exception{return client.put(path(),"application/json",body(group,versions),client.csrf());}
    private String schedulePath(long id){return "/api/job-postings/"+posting+"/schedules/"+id;}
    private void remove(long id)throws Exception{var result=owner.post(schedulePath(id)+"/cancel","application/json",json(Map.of("expectedTermsVersion",1)),owner.csrf());assertThat(result.statusCode()).as(result.body()).isEqualTo(200);}
    private void closeRecruitment(long id)throws Exception{String root=schedulePath(id)+"/recruitment-close";var preview=owner.get(root+"/preview");assertThat(preview.statusCode()).isEqualTo(200);var result=owner.post(root,"application/json",json(Map.of("expectedTargetsVersion",JsonPath.<String>read(preview.body(),"$.targetsVersion"))),owner.csrf(),Map.of("Idempotency-Key",key()));assertThat(result.statusCode()).as(result.body()).isEqualTo(200);}
    private HttpResponse<String> confirm(int version)throws Exception{return workerClient.post("/api/me/applications/"+application+"/condition-confirmation","application/json",json(Map.of("termsVersion",version)),workerClient.csrf());}
    private String applyPath(){return "/api/job-postings/"+posting+"/applications";}
    private static String key(){return UUID.randomUUID().toString();}
    private HttpResponse<String> applyResponse(FarmAuthClient client,long s,String key)throws Exception{return client.post(applyPath(),"application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),client.csrf(),Map.of("Idempotency-Key",key));}
    private HttpResponse<String> selection(FarmAuthClient client,long app,int v,FarmAuthClient.CsrfHeader csrf)throws Exception{return client.post(schedulePath(schedule)+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",v)),csrf);}
    private static void success(HttpResponse<String> r,boolean changed){assertThat(r.statusCode()).as(r.body()).isEqualTo(200);assertThat(JsonPath.<Boolean>read(r.body(),"$.changed")).isEqualTo(changed);}
    private List<Map<String,Object>> stableSchedules(){var rows=jdbc.queryForList("SELECT * FROM work_schedule ORDER BY id");for(var row:rows){row.remove("terms_version");row.remove("updated_at");}return rows;}
    private Map<String,Object> stablePosting(){var row=jdbc.queryForMap("SELECT * FROM job_posting WHERE id=?",posting);row.remove("work_group_id");row.remove("updated_at");return row;}
    private List<Object> workHistory(){return List.of(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"));}
    private List<Object> closureHistory(){return List.of(jdbc.queryForList("SELECT * FROM recruitment_closure ORDER BY id"),jdbc.queryForList("SELECT * FROM recruitment_close_receipt ORDER BY id"));}
    private List<Object> snapshot(){return List.of(workHistory(),closureHistory(),jdbc.queryForList("SELECT * FROM job_posting ORDER BY id"),jdbc.queryForList("SELECT * FROM work_schedule ORDER BY id"),jdbc.queryForList("SELECT * FROM work_schedule_revision ORDER BY id"),jdbc.queryForList("SELECT * FROM application ORDER BY id"),jdbc.queryForList("SELECT * FROM application_condition_acknowledgement ORDER BY id"),jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id"));}
    private Member account(MemberRole role){return members.saveAndFlush(new Member("group-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"일정 수정 통합 계정",role));}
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
