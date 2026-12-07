package com.wonday.farm.application.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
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
import com.wonday.farm.application.repository.ApplicationReceiptRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import org.springframework.dao.DataAccessResourceFailureException;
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

// 실제 HTTP·Security·전용 MySQL에서 변경 이후 회차와 정원/약정 보존을 함께 검증한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+ApplicationReentryHttpIntegrationTest.TOKEN)
class ApplicationReentryHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="application-reentry-integration-only-token";
    private static final String PASSWORD="application-reentry-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired WorkScheduleRepository schedules;
    @Autowired jakarta.persistence.EntityManager entities;
    @MockitoBean(name="jobClock") Clock jobClock;
    @MockitoBean(name="insuranceChangeClock") Clock changeClock;
    @MockitoBean(name="workCompletionClock") Clock completionClock;
    @MockitoBean(name="farmWonbankClock") Clock wonbankClock;
    @MockitoSpyBean ApplicationReceiptRepository receipts;
    private final AtomicReference<Instant> now=new AtomicReference<>();
    private final List<FarmAuthClient> clients=new ArrayList<>();
    private Member employer;
    private Member worker;
    private FarmAuthClient owner;
    private FarmAuthClient workerClient;
    private long posting;
    private long schedule;
    private long application;
    private long assignment;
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
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'재지원 통합 공고','회차와 정원 검증',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',1,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        workerClient=login(worker);long[] initial=applyAndSelect(workerClient,schedule);application=initial[0];assignment=initial[1];
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}




    @Test void cancellationAllowsRoundTwoAndNewSelectionWhileOldReceiptsAndWorkStayImmutable() throws Exception {
        String firstKey=jdbc.queryForObject("SELECT request_key FROM application_receipt WHERE worker_id=?",String.class,worker.getId());
        var firstReceipt=applyResponse(workerClient,schedule,firstKey);assertThat(firstReceipt.statusCode()).isEqualTo(200);
        var cancelled=cancel(owner,assignment,weather("취소 후 재지원"));assertThat(cancelled.statusCode()).isEqualTo(200);assertCounts(1,0);
        var oldAgreement=jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id");var oldEvent=eventHistory();var oldApplication=stableApplication(application);
        String secondKey=key();var reapplied=applyResponse(workerClient,schedule,secondKey);assertThat(reapplied.statusCode()).as(reapplied.body()).isEqualTo(201);
        long second=number(reapplied,"$.applications[0].applicationId");assertThat(second).isNotEqualTo(application);assertThat(number(reapplied,"$.applications[0].applicationRound")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=0 AND status='SELECTED'",application)).isEqualTo(1);
        assertThat(stableApplication(application)).isEqualTo(oldApplication);assertOneCurrent(2);assertThat(eventHistory()).isEqualTo(oldEvent);
        var replay=applyResponse(workerClient,schedule,secondKey);assertThat(replay.statusCode()).isEqualTo(200);sameBody(reapplied,replay);
        var oldReplay=applyResponse(workerClient,schedule,firstKey);assertThat(oldReplay.statusCode()).isEqualTo(200);sameBody(firstReceipt,oldReplay);
        long replacement=select(second,schedule);assertThat(replacement).isNotEqualTo(assignment);assertCounts(1,1);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment WHERE id=?",assignment)).isEqualTo(oldAgreement);
        assertThat(eventHistory()).isEqualTo(oldEvent);
        error(selection(owner,application,owner.csrf()),409,"WORK_ASSIGNMENT_CANCELLED");
        var selectedReplay=selection(owner,second,owner.csrf());assertThat(selectedReplay.statusCode()).isEqualTo(200);assertThat(number(selectedReplay,"$.assignmentId")).isEqualTo(replacement);
    }

    @ParameterizedTest @ValueSource(ints={2,3})
    void repeatedCancelReapplySelectDoesNotInflateApplicantOrConfirmedCounts(int rounds) throws Exception {
        long currentAssignment=assignment;
        for(int round=2;round<=rounds;round++){
            assertThat(cancel(owner,currentAssignment,weather("회차 "+round)).statusCode()).isEqualTo(200);assertCounts(1,0);
            long next=apply(workerClient,schedule);assertOneCurrent(round);currentAssignment=select(next,schedule);assertCounts(1,1);
        }
        assertThat(count("SELECT COUNT(*) FROM work_assignment")).isEqualTo(rounds);
        assertThat(count("SELECT COUNT(*) FROM work_change WHERE change_type='CANCELLED'")).isEqualTo(rounds-1);
        assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND work_schedule_id=? AND is_current=0",worker.getId(),schedule)).isEqualTo(rounds-1);
        assertThat(jdbc.queryForList("SELECT application_round FROM application ORDER BY application_round",Integer.class)).containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1,rounds).boxed().toList());
    }

    @Test void cancellationFreesOneSlotForDifferentWorkerAndFullSlotBlocksOriginalWorker() throws Exception {
        assertThat(cancel(owner,assignment,weather("자리 반환")).statusCode()).isEqualTo(200);assertCounts(1,0);
        var other=login(account(MemberRole.WORKER));long app=apply(other,schedule);select(app,schedule);assertCounts(2,1);
        var saved=state();error(applyResponse(workerClient,schedule,key()),409,"CAPACITY_FULL");assertThat(state()).isEqualTo(saved);assertOneCurrent(1);
    }

    @ParameterizedTest @ValueSource(strings={"EARLY_ENDED","COMPLETED"})
    void finishedWorkDoesNotPermitSameWorkerReentryEvenWithSpareCapacity(String status) throws Exception {
        jdbc.update("UPDATE job_posting SET default_headcount=2 WHERE id=?",posting);finish(status);assertCounts(1,1);var saved=state();
        error(applyResponse(workerClient,schedule,key()),409,"ALREADY_CONFIRMED");assertThat(state()).isEqualTo(saved);assertOneCurrent(1);
    }

    @ParameterizedTest @ValueSource(strings={"CONFIRMED","EARLY_ENDED","COMPLETED"})
    void occupyingWorkKeepsSingleCapacityFullForOtherWorkers(String status) throws Exception {
        if(!status.equals("CONFIRMED"))finish(status);var other=login(account(MemberRole.WORKER));var saved=state();
        error(applyResponse(other,schedule,key()),409,"CAPACITY_FULL");assertThat(state()).isEqualTo(saved);assertCounts(1,1);
    }

    @ParameterizedTest @ValueSource(strings={"EARLY_ENDED","COMPLETED"})
    void selectionReplayOfFinishedWorkReturnsOriginalAssignmentWithoutNewSlot(String status) throws Exception {
        finish(status);var saved=state();var replay=selection(owner,application,owner.csrf());assertThat(replay.statusCode()).as(replay.body()).isEqualTo(200);
        assertThat(JsonPath.<String>read(replay.body(),"$.workStatus")).isEqualTo(status);assertThat(number(replay,"$.assignmentId")).isEqualTo(assignment);assertThat(state()).isEqualTo(saved);assertCounts(1,1);
    }

    @ParameterizedTest @ValueSource(strings={"PAUSED","CLOSED","REMOVED"})
    void cancellationDoesNotOverrideRecruitmentStateForReapplication(String status) throws Exception {
        assertThat(cancel(owner,assignment,weather("상태 제한")).statusCode()).isEqualTo(200);jdbc.update("UPDATE work_schedule SET status=? WHERE id=?",status,schedule);var saved=state();
        error(applyResponse(workerClient,schedule,key()),409,status.equals("PAUSED")?"RECRUITMENT_PAUSED":status.equals("CLOSED")?"RECRUITMENT_CLOSED":"RECRUITMENT_CANCELLED");assertThat(state()).isEqualTo(saved);assertOneCurrent(1);assertCounts(1,0);
    }

    @ParameterizedTest @ValueSource(strings={"at","after"})
    void cancelledAssignmentDoesNotBypassReapplicationStartBoundary(String moment) throws Exception {
        assertThat(cancel(owner,assignment,weather("시작 제한")).statusCode()).isEqualTo(200);now.set(moment.equals("at")?start:start.plusSeconds(1));var saved=state();
        error(applyResponse(workerClient,schedule,key()),409,"SCHEDULE_STARTED");assertThat(state()).isEqualTo(saved);assertOneCurrent(1);
    }

    @Test void secondRoundPendingRejectsDifferentKeyButReplaysItsSuccessfulKey() throws Exception {
        assertThat(cancel(owner,assignment,weather("대기 중복" )).statusCode()).isEqualTo(200);String key=key();var second=applyResponse(workerClient,schedule,key);assertThat(second.statusCode()).isEqualTo(201);var saved=state();
        error(applyResponse(workerClient,schedule,key()),409,"ALREADY_APPLIED");assertThat(state()).isEqualTo(saved);
        var replay=applyResponse(workerClient,schedule,key);assertThat(replay.statusCode()).isEqualTo(200);sameBody(second,replay);assertThat(state()).isEqualTo(saved);assertOneCurrent(2);assertCounts(1,0);
    }

    @Test void cancelledOldSelectionCannotBeRevivedBeforeOrAfterReapplication() throws Exception {
        assertThat(cancel(owner,assignment,weather("과거 약정" )).statusCode()).isEqualTo(200);var saved=state();
        error(selection(owner,application,owner.csrf()),409,"WORK_ASSIGNMENT_CANCELLED");assertThat(state()).isEqualTo(saved);
        apply(workerClient,schedule);saved=state();error(selection(owner,application,owner.csrf()),409,"WORK_ASSIGNMENT_CANCELLED");assertThat(state()).isEqualTo(saved);assertCounts(1,0);
    }

    @Test void allDateCancellationClosesReentryUntilExplicitlyReopened() throws Exception {
        var preview=owner.get(allPath()+"/preview");assertThat(preview.statusCode()).isEqualTo(200);String version=JsonPath.read(preview.body(),"$.targetsVersion");
        var cancelled=owner.post(allPath(),"application/json",json(Map.of("expectedTargetsVersion",version,"reasonCode","OTHER")),owner.csrf(),Map.of("Idempotency-Key",key()));assertThat(cancelled.statusCode()).as(cancelled.body()).isEqualTo(200);
        var saved=state();error(applyResponse(workerClient,schedule,key()),409,"RECRUITMENT_CLOSED");assertThat(state()).isEqualTo(saved);assertCounts(1,0);
        // 재개 API의 검증이 아니라 재개된 상태의 재지원/재선정 계약을 검사하는 fixture다.
        jdbc.update("UPDATE work_schedule SET status='OPEN' WHERE id=?",schedule);var history=eventHistory();long app=apply(workerClient,schedule);select(app,schedule);assertOneCurrent(2);assertCounts(1,1);assertThat(eventHistory()).isEqualTo(history);
    }

    @Test void cancelledRoundOnOneDateDoesNotBlockOtherDateApplicationOrCounts() throws Exception {
        assertThat(cancel(owner,assignment,weather("날짜 격리" )).statusCode()).isEqualTo(200);long other=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));long app=apply(workerClient,other);select(app,other);
        long sameDate=apply(workerClient,schedule);select(sameDate,schedule);assertCounts(1,1);assertThat(schedules.countOccupyingAssignments(other)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND work_schedule_id=? AND is_current=1",worker.getId(),other)).isEqualTo(1);
    }

    @Test void reapplicationReceiptFailureRestoresOldCurrentRoundAndCanRetrySameKey() throws Exception {
        assertThat(cancel(owner,assignment,weather("재지원 롤백" )).statusCode()).isEqualTo(200);var saved=state();String key=key();var reached=new AtomicBoolean();
        doAnswer(invocation->{entities.flush();assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND work_schedule_id=?",worker.getId(),schedule)).isEqualTo(2);
            assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=0",application)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND work_schedule_id=? AND is_current=1 AND application_round=2",worker.getId(),schedule)).isEqualTo(1);
            reached.set(true);throw new DataAccessResourceFailureException("test-only reapplication receipt failure");
        }).when(receipts).saveAndFlush(org.mockito.ArgumentMatchers.any());
        error(applyResponse(workerClient,schedule,key),503,"SERVICE_UNAVAILABLE");assertThat(reached).isTrue();assertThat(state()).isEqualTo(saved);assertOneCurrent(1);
        org.mockito.Mockito.reset(receipts);var retry=applyResponse(workerClient,schedule,key);assertThat(retry.statusCode()).as(retry.body()).isEqualTo(201);assertOneCurrent(2);assertCounts(1,0);
    }

    @Test @Timeout(45) void simultaneousDifferentKeyReapplicationsCreateOnlyOneCurrentRound() throws Exception {
        assertThat(cancel(owner,assignment,weather("동시 재지원" )).statusCode()).isEqualTo(200);var other=login(worker);var c1=workerClient.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return workerClient.post(applyPath(),"application/json",applyBody(schedule),c1,Map.of("Idempotency-Key",key()));});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.post(applyPath(),"application/json",applyBody(schedule),c2,Map.of("Idempotency-Key",key()));});
            try {assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var ra=a.get(20,TimeUnit.SECONDS);var rb=b.get(20,TimeUnit.SECONDS);assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(201,409);error(ra.statusCode()==409?ra:rb,409,"ALREADY_APPLIED");
                assertOneCurrent(2);assertThat(count("SELECT COUNT(*) FROM application_receipt WHERE worker_id=?",worker.getId())).isEqualTo(2);assertCounts(1,0);
            }finally {gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @Test @Timeout(45) void twoCandidatesCompetingForReleasedSlotCannotOverfillCapacity() throws Exception {
        assertThat(cancel(owner,assignment,weather("빈 정원 선정" )).statusCode()).isEqualTo(200);long first=apply(workerClient,schedule);long second=apply(login(account(MemberRole.WORKER)),schedule);
        var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return selection(owner,first,c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return selection(other,second,c2);});
            try {assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var ra=a.get(20,TimeUnit.SECONDS);var rb=b.get(20,TimeUnit.SECONDS);assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(201,409);error(ra.statusCode()==409?ra:rb,409,"CAPACITY_FULL");
                assertCounts(2,1);assertThat(count("SELECT COUNT(*) FROM work_assignment")).isEqualTo(2);assertThat(count("SELECT COUNT(*) FROM work_change WHERE assignment_id=?",assignment)).isEqualTo(1);
                long loser=ra.statusCode()==409?first:second;assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='PENDING'",loser)).isEqualTo(1);
            }finally {gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    private void finish(String status)throws Exception {
        HttpResponse<String> result;
        if(status.equals("EARLY_ENDED")){now.set(start.plusSeconds(7200));result=owner.post("/api/work-assignments/"+assignment+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","OTHER")),owner.csrf());}
        else {now.set(start.plusSeconds(9*3600));result=owner.post("/api/work-assignments/"+assignment+"/completion","application/json","",owner.csrf());}
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
    }
    private String allPath(){return "/api/job-postings/"+posting+"/schedules/"+schedule+"/work-cancellations";}
    private String applyPath(){return "/api/job-postings/"+posting+"/applications";}
    private static String key(){return UUID.randomUUID().toString();}
    private static String applyBody(long s){return json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1))));}
    private HttpResponse<String> applyResponse(FarmAuthClient client,long s,String key)throws Exception{return client.post(applyPath(),"application/json",applyBody(s),client.csrf(),Map.of("Idempotency-Key",key));}
    private HttpResponse<String> selection(FarmAuthClient client,long app,FarmAuthClient.CsrfHeader csrf)throws Exception{return client.post("/api/job-postings/"+posting+"/schedules/"+schedule+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",1)),csrf);}
    private void assertOneCurrent(int round){assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND work_schedule_id=? AND is_current=1 AND application_round=?",worker.getId(),schedule,round)).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND work_schedule_id=? AND is_current=1",worker.getId(),schedule)).isEqualTo(1);}
    private void assertCounts(long applicants,long confirmed){assertThat(schedules.countOccupyingAssignments(schedule)).isEqualTo(confirmed);var row=schedules.countOwnedSchedules(employer.getId()).stream().filter(v->v.getWorkScheduleId()==schedule).findFirst().orElseThrow();assertThat(row.getApplicantCount()).isEqualTo(applicants);assertThat(row.getConfirmedCount()).isEqualTo(confirmed);}
    private Map<String,Object> stableApplication(long id){var saved=new java.util.LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM application WHERE id=?",id));saved.remove("is_current");saved.remove("current_marker");return saved;}
    private List<Object> eventHistory(){return List.of(jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"));}
    private List<Object> state(){var saved=new ArrayList<Object>();for(String table:List.of("work_schedule","application","work_assignment","work_change","work_change_version","insurance_change_stream","farm_notification","application_receipt","application_request_lock"))saved.add(jdbc.queryForList("SELECT * FROM "+table+" ORDER BY "+(table.equals("insurance_change_stream")||table.equals("application_request_lock")?"worker_id":"id")));return saved;}
    private Member account(MemberRole role){return members.saveAndFlush(new Member("reentry-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"재지원 통합 계정",role));}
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
