package com.wonday.farm.work.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mockingDetails;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;

import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.notification.NotificationWriter;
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
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

// 실제 HTTP·DB의 완료 기록과 취소/조기 종료 상호 배제를 검증한다. 시계만 제어한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+WorkCompletionHttpIntegrationTest.TOKEN)
class WorkCompletionHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="work-completion-integration-only-token";
    private static final String PASSWORD="work-completion-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean(name="workCompletionClock") Clock completionClock;
    @MockitoBean(name="farmWonbankClock") Clock wonbankClock;
    @MockitoBean(name="insuranceChangeClock") Clock changeClock;
    // 정상 처리는 실제 구현이다. 롤백 테스트 한 건에서 실제 알림 저장 후 실패를 주입한다.
    @MockitoSpyBean NotificationWriter notifications;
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

    @BeforeEach void fixtures() throws Exception {
        employer=account(MemberRole.EMPLOYER);worker=account(MemberRole.WORKER);
        LocalDate date=LocalDate.now(ZoneOffset.UTC).plusDays(30);
        start=date.atTime(8,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        end=date.atTime(17,0,0,123456000).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        now.set(end.plusSeconds(3600));
        when(completionClock.instant()).thenAnswer(invocation->now.get());
        when(wonbankClock.instant()).thenAnswer(invocation -> now.get());
        when(changeClock.instant()).thenAnswer(invocation->now.get());
        posting=insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,default_headcount,"
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'완료 통합 공고','완료와 상태 검증',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,status,terms_version)"
            + " VALUES (?,?,?,?,'OPEN',1)",posting,date,date.atTime(8,0),date.atTime(17,0,0,123456000));
        owner=login(employer);var applicant=login(worker);
        var applied=apply(applicant);assertThat(applied.statusCode()).as(applied.body()).isEqualTo(201);application=number(applied,"$.applications[0].applicationId");
        var selected=owner.post("/api/job-postings/"+posting+"/schedules/"+schedule+"/applications/"+application+"/selection",
            "application/json",json(Map.of("termsVersion",1)),owner.csrf());
        assertThat(selected.statusCode()).as(selected.body()).isEqualTo(201);assignment=number(selected,"$.assignmentId");
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}

    @Test void completionCommitsActorTimeNotificationAndPreservesAgreementApplicationAndFeed() throws Exception {
        var agreement=agreement();var app=jdbc.queryForList("SELECT * FROM application");var receipts=jdbc.queryForList("SELECT * FROM application_receipt");
        now.set(end.plusSeconds(3600).plusNanos(789));
        var result=complete(owner);assertCompletion(result,now.get().truncatedTo(ChronoUnit.MICROS));
        assertCompleted();assertThat(agreement()).isEqualTo(agreement);
        assertThat(jdbc.queryForList("SELECT * FROM application")).isEqualTo(app);
        assertThat(jdbc.queryForList("SELECT * FROM application_receipt")).isEqualTo(receipts);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='COMPLETED' AND recipient_id=? AND recipient_role='WORKER'"
            + " AND application_id=? AND event_key=? AND job_posting_id=? AND work_schedule_id=?"
            + " AND title='완료 통합 공고' AND worker_name IS NULL AND work_date=(SELECT agreed_work_date FROM work_assignment WHERE id=?)",
            worker.getId(),application,"completed:"+assignment,posting,schedule,assignment)).isEqualTo(1);
        assertNoChanges();
        var service=new FarmAuthClient(port);clients.add(service);
        var feed=service.get("/api/internal/insurance/workers/"+worker.getId()+"/work-changes","Authorization","Bearer "+TOKEN);
        assertThat(feed.statusCode()).as(feed.body()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(feed.body(),"$.items")).isEmpty();
        // 피드 조회는 순번 0의 스트림/커서를 생성할 수 있지만 완료 자체는 변경 버전을 발행하지 않는다.
        assertThat(count("SELECT COUNT(*) FROM work_change_version")).isZero();
    }

    @Test void repeatedCompletionKeepsFirstActorTimeAndNotificationDespiteLaterClockAndPostingChanges() throws Exception {
        var first=complete(owner);assertThat(first.statusCode()).isEqualTo(200);
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");var alerts=jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id");
        jdbc.update("UPDATE job_posting SET default_daily_wage=150000,work_location='변경 가상 작업지' WHERE id=?",posting);
        jdbc.update("UPDATE work_schedule SET terms_version=2,status='CLOSED' WHERE id=?",schedule);
        // 완료가 이미 기록됐다면 시각 검사를 다시 적용하지 않는다.
        now.set(start.minusSeconds(3600));var replay=complete(owner);
        assertThat(replay.statusCode()).isEqualTo(200);sameBody(replay,first);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);
        assertThat(jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id")).isEqualTo(alerts);assertNoChanges();
    }

    @ParameterizedTest @ValueSource(strings={"beforeNano","beforeMicro","exact","afterNano","afterMicro"})
    void completionBoundaryUsesAgreedEndAndMicrosecondStorage(String boundary) throws Exception {
        now.set(switch(boundary){case "beforeNano"->end.minusNanos(1);case "beforeMicro"->end.minusNanos(1000);
            case "exact"->end;case "afterNano"->end.plusNanos(1);case "afterMicro"->end.plusNanos(1000);default->throw new AssertionError(boundary);});
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");var result=complete(owner);
        if(boundary.startsWith("before")){
            error(result,409,"WORK_NOT_FINISHED");assertUncompleted();assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);
        }else{assertCompletion(result,now.get().truncatedTo(ChronoUnit.MICROS));assertCompleted();}
        assertNoChanges();
    }

    @Test void completionRequiresCsrfEmployerLoginAndOwnership() throws Exception {
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");
        assertThat(owner.post(path(assignment),"application/json","",null).statusCode()).isEqualTo(403);
        assertThat(complete(login(worker)).statusCode()).isEqualTo(403);
        error(complete(login(account(MemberRole.EMPLOYER))),404,"WORK_ASSIGNMENT_NOT_FOUND");
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);assertThat(complete(anonymous).statusCode()).isEqualTo(401);
        assertUncompleted();assertNoChanges();assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missing","zero","negative","text","overflow"})
    void missingAndInvalidIdsCannotCompleteOtherWork(String invalid) throws Exception {
        String id=switch(invalid){case "missing"->Long.toString(assignment+1000000);case "zero"->"0";case "negative"->"-1";
            case "text"->"abc";case "overflow"->"9223372036854775808";default->throw new AssertionError(invalid);};
        var result=owner.post("/api/work-assignments/"+id+"/completion","application/json","",owner.csrf());
        error(result,invalid.equals("missing")?404:400,invalid.equals("missing")?"WORK_ASSIGNMENT_NOT_FOUND":"INVALID_REQUEST");
        assertUncompleted();assertNoChanges();
    }

    @Test void actuallyCancelledWorkCannotBeCompleted() throws Exception {
        now.set(start.minusSeconds(3600));assertThat(cancel(owner).statusCode()).isEqualTo(200);var saved=state();
        now.set(end.plusSeconds(3600));error(complete(owner),409,"WORK_ALREADY_CANCELLED");assertThat(state()).isEqualTo(saved);assertUncompleted();
    }

    @Test void actuallyEarlyEndedWorkCannotBeCompletedEvenAfterPlannedEnd() throws Exception {
        now.set(start.plusSeconds(7200));assertThat(early(owner).statusCode()).isEqualTo(200);var saved=state();
        now.set(end.plusSeconds(3600));error(complete(owner),409,"WORK_ALREADY_EARLY_ENDED");assertThat(state()).isEqualTo(saved);assertUncompleted();
    }

    @Test void actualCompletionPreventsCancellationAndEarlyEnd() throws Exception {
        assertThat(complete(owner).statusCode()).isEqualTo(200);var saved=state();
        error(cancel(owner),409,"WORK_ALREADY_COMPLETED");error(early(owner),409,"WORK_ALREADY_COMPLETED");
        assertThat(state()).isEqualTo(saved);assertCompleted();assertNoChanges();
    }

    @Test @Timeout(45) void simultaneousCompletionReplaysOneSavedResultAndOneNotification() throws Exception {
        var a=login(employer);var b=login(employer);var result=race(()->complete(a),()->complete(b));
        assertThat(result.get(0).statusCode()).isEqualTo(200);assertThat(result.get(1).statusCode()).isEqualTo(200);sameBody(result.get(0),result.get(1));
        assertCompleted();assertNoChanges();
    }

    @ParameterizedTest @ValueSource(strings={"cancel","early"}) @Timeout(45)
    void completionAndChangeRaceCannotCommitBothStates(String change) throws Exception {
        now.set(end);var a=login(employer);var b=login(employer);
        var result=race(()->complete(a),()->change.equals("cancel")?cancel(b):early(b));
        var completed=result.get(0);var changed=result.get(1);
        if(change.equals("cancel")){
            assertThat(completed.statusCode()).as(completed.body()).isEqualTo(200);
            assertThat(changed.statusCode()).isEqualTo(409);
            assertThat(JsonPath.<String>read(changed.body(),"$.code")).isIn("WORK_ALREADY_STARTED","WORK_ALREADY_COMPLETED");
            assertCompleted();assertNoChanges();
        }else{
            assertThat(List.of(completed.statusCode(),changed.statusCode())).containsExactlyInAnyOrder(200,409);
            if(completed.statusCode()==200){error(changed,409,"WORK_ALREADY_COMPLETED");assertCompleted();assertNoChanges();}
            else{
                error(completed,409,"WORK_ALREADY_EARLY_ENDED");assertUncompleted();
                assertThat(count("SELECT COUNT(*) FROM work_change WHERE assignment_id=? AND change_type='EARLY_ENDED'",assignment)).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM work_change_version")).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='EARLY_ENDED'")).isEqualTo(1);
            }
        }
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind IN ('COMPLETED','EARLY_ENDED','WORK_CANCELLED')")).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"timeOnly","actorOnly"})
    void mysqlCompletionPairCheckRejectsPartialValues(String partial) {
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");
        String sql=partial.equals("timeOnly")?"UPDATE work_assignment SET completed_at_utc=UTC_TIMESTAMP(6) WHERE id=?"
            :"UPDATE work_assignment SET completed_by="+employer.getId()+" WHERE id=?";
        assertThatThrownBy(()->jdbc.update(sql,assignment)).isInstanceOfSatisfying(DataAccessException.class,failure->
            assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,cause->{
                assertThat(cause.getErrorCode()).isEqualTo(3819);assertThat(cause.getSQLState()).isEqualTo("HY000");
                assertThat(cause.getMessage()).contains("ck_assignment_completion");
            }));
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);assertUncompleted();
    }

    @Test void mysqlCompletionActorForeignKeyRejectsUnknownMember() {
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");
        assertThatThrownBy(()->jdbc.update("UPDATE work_assignment SET completed_at_utc=UTC_TIMESTAMP(6),completed_by=? WHERE id=?",
            employer.getId()+1000000,assignment)).isInstanceOfSatisfying(DataAccessException.class,failure->
                assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,cause->{
                    assertThat(cause.getErrorCode()).isEqualTo(1452);assertThat(cause.getMessage()).contains("fk_assignment_completed_by");
                }));
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);assertUncompleted();
    }

    @ParameterizedTest @ValueSource(strings={"null","blank","unknown"})
    void unusableAgreementTimezoneCannotWriteCompletion(String invalid) throws Exception {
        String zone=switch(invalid){case "null"->null;case "blank"->" ";case "unknown"->"No/Such_Zone";default->throw new AssertionError(invalid);};
        jdbc.update("UPDATE work_assignment SET agreed_time_zone=? WHERE id=?",zone,assignment);
        var saved=jdbc.queryForList("SELECT * FROM work_assignment");error(complete(owner),503,"SERVICE_UNAVAILABLE");
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(saved);assertUncompleted();assertNoChanges();
    }

    @Test void notificationFailureAfterRealFlushRollsBackCompletionAndNotification() throws Exception {
        var saved=state();var reached=new AtomicBoolean();
        // D-2: 스텁 등록은 MANDATORY 프록시를 통과하지 않고 대상 spy에만 한다.
        // 실제 HTTP 요청은 원래 서비스 빈의 트랜잭션 프록시를 그대로 거친다.
        NotificationWriter target=AopTestUtils.getUltimateTargetObject(notifications);
        assertThat(mockingDetails(target).isSpy()).isTrue();
        doAnswer(invocation->{
            invocation.callRealMethod();
            // 이 콜백은 HTTP 트랜잭션 스레드다. 실제 JPA flush와 알림 INSERT를 확인한 뒤 실패시킨다.
            assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE id=? AND completed_at_utc IS NOT NULL AND completed_by=?",assignment,employer.getId())).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='COMPLETED'")).isEqualTo(1);reached.set(true);
            throw new DataAccessResourceFailureException("simulated completion notification failure");
        }).when(target).completed(assignment);
        error(complete(owner),503,"SERVICE_UNAVAILABLE");assertThat(reached.get()).isTrue();
        assertThat(state()).isEqualTo(saved);assertUncompleted();assertNoChanges();
    }

    @Test void reselectingCompletedWorkReturnsCompletedStatusWithoutAnotherAssignment() throws Exception {
        assertThat(complete(owner).statusCode()).isEqualTo(200);var saved=state();
        var result=owner.post("/api/job-postings/"+posting+"/schedules/"+schedule+"/applications/"+application+"/selection",
            "application/json",json(Map.of("termsVersion",1)),owner.csrf());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(JsonPath.<String>read(result.body(),"$.workStatus")).isEqualTo("COMPLETED");assertThat(number(result,"$.assignmentId")).isEqualTo(assignment);
        assertThat(state()).isEqualTo(saved);
    }

    @Test void completedAssignmentBlocksReapplicationWithoutNewRoundOrReceipt() throws Exception {
        var applicant=login(worker);assertThat(complete(owner).statusCode()).isEqualTo(200);
        var apps=jdbc.queryForList("SELECT * FROM application");var receipts=jdbc.queryForList("SELECT * FROM application_receipt");
        error(apply(applicant),409,"ALREADY_CONFIRMED");
        assertThat(jdbc.queryForList("SELECT * FROM application")).isEqualTo(apps);
        assertThat(jdbc.queryForList("SELECT * FROM application_receipt")).isEqualTo(receipts);assertCompleted();
    }

    private List<HttpResponse<String>> race(java.util.concurrent.Callable<HttpResponse<String>> a,java.util.concurrent.Callable<HttpResponse<String>> b)throws Exception{
        var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var one=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");return a.call();});
            var two=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");return b.call();});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();return List.of(one.get(20,TimeUnit.SECONDS),two.get(20,TimeUnit.SECONDS));}
            finally{gate.countDown();one.cancel(true);two.cancel(true);pool.shutdownNow();}
        }
    }
    private Member account(MemberRole role){return members.saveAndFlush(new Member("completion-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"완료 통합 계정",role));}
    private FarmAuthClient login(Member m)throws Exception{var c=new FarmAuthClient(port);clients.add(c);assertThat(c.login(m.getLoginId(),PASSWORD,c.csrf()).statusCode()).isEqualTo(204);return c;}
    private long insert(String sql,Object...args){var keys=new GeneratedKeyHolder();jdbc.update(c->{var ps=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)ps.setObject(i+1,args[i]);return ps;},keys);return java.util.Objects.requireNonNull(keys.getKey()).longValue();}
    private HttpResponse<String> apply(FarmAuthClient c)throws Exception{return c.post("/api/job-postings/"+posting+"/applications","application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",schedule,"termsVersion",1)))),c.csrf(),Map.of("Idempotency-Key",UUID.randomUUID().toString()));}
    private static String path(long id){return "/api/work-assignments/"+id+"/completion";}
    private HttpResponse<String> complete(FarmAuthClient c)throws Exception{return c.post(path(assignment),"application/json","",c.csrf());}
    private HttpResponse<String> cancel(FarmAuthClient c)throws Exception{return c.post("/api/work-assignments/"+assignment+"/cancellation","application/json",json(Map.of("reasonCode","OTHER","reasonDetail","취소")),c.csrf());}
    private HttpResponse<String> early(FarmAuthClient c)throws Exception{return c.post("/api/work-assignments/"+assignment+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","OTHER","reasonDetail","조기 종료")),c.csrf());}
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private Map<String,Object> agreement(){var row=new LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM work_assignment WHERE id=?",assignment));row.remove("completed_at_utc");row.remove("completed_by");return row;}
    private void assertCompletion(HttpResponse<String> r,Instant expected) {
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(number(r,"$.assignmentId")).isEqualTo(assignment);
        String completedAt=JsonPath.read(r.body(),"$.completedAt");
        assertThat(OffsetDateTime.parse(completedAt).toInstant()).isEqualTo(expected);
        // D-1: JDBC의 제네릭 반환형을 먼저 확정해 AssertJ 오버로드 추론 충돌을 피한다.
        LocalDateTime stored=jdbc.queryForObject("SELECT completed_at_utc FROM work_assignment WHERE id=?",
            (rows,n)->rows.getObject(1,LocalDateTime.class),assignment);
        assertThat(stored).isEqualTo(LocalDateTime.ofInstant(expected,ZoneOffset.UTC));
    }
    private void assertCompleted(){assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE id=? AND completed_at_utc IS NOT NULL AND completed_by=?",assignment,employer.getId())).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='COMPLETED'")).isEqualTo(1);}
    private void assertUncompleted(){assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE id=? AND completed_at_utc IS NULL AND completed_by IS NULL",assignment)).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='COMPLETED'")).isZero();}
    private void assertNoChanges(){assertThat(count("SELECT COUNT(*) FROM insurance_change_stream")).isZero();assertThat(count("SELECT COUNT(*) FROM work_change")).isZero();assertThat(count("SELECT COUNT(*) FROM work_change_version")).isZero();assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind IN ('WORK_CANCELLED','EARLY_ENDED')")).isZero();}
    private List<Object> state(){return List.of(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"),jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id"));}
    private static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    private static void sameBody(HttpResponse<String> a,HttpResponse<String> b){assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));}
    private static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(JsonPath.<String>read(r.body(),"$.code")).isEqualTo(code);}
}
