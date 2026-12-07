package com.wonday.farm.work.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;

import java.net.http.HttpResponse;
import java.sql.Statement;
import java.time.LocalDate;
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

// 실제 HTTP·세션·CSRF·서비스 트랜잭션·MySQL을 사용한다. 저장소 spy/mock은 사용하지 않는다.
// fixture만 직접 저장하고 지원·선정·조건 확인·철회는 정식 API로 실행한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkSelectionHttpIntegrationTest extends FarmIntegrationTestSupport {
    private static final String PASSWORD="selection-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    private final List<FarmAuthClient> clients=new ArrayList<>();
    private Member employer;
    private Member worker;
    private long posting;
    private long schedule;
    private long otherSchedule;

    @BeforeEach void fixtures() {
        employer=account(MemberRole.EMPLOYER); worker=account(MemberRole.WORKER);
        posting=insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,"
            + "default_headcount,default_daily_wage,time_zone,work_group_id,latitude,longitude)"
            + " VALUES (?,'선정 통합 공고','약정 복사 검증','TEST-CROP','경기도 이천시 가상 작업지',"
            + "2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        LocalDate future=LocalDate.now(ZoneOffset.UTC).plusDays(30);
        schedule=createSchedule(future); otherSchedule=createSchedule(future.plusDays(1));
    }
    @AfterEach void closeClients() { clients.forEach(FarmAuthClient::close); }

    @Test void selectionCommitsStatusFullAgreementAndExactlyOneNotification() throws Exception {
        var applicant=login(worker); long app=apply(applicant);
        var response=select(login(employer),app,1);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(JsonPath.<String>read(response.body(),"$.status")).isEqualTo("SELECTED");
        assertThat(JsonPath.<String>read(response.body(),"$.workStatus")).isEqualTo("CONFIRMED");
        assertThat(number(response,"$.workerId")).isEqualTo(worker.getId());
        long assignment=number(response,"$.assignmentId");
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='SELECTED' AND is_current=1"
            + " AND application_round=1 AND applied_terms_version=1",app)).isEqualTo(1);
        // 날짜·시간은 JDBC 표시 변환을 거치지 않고 같은 DB의 원본 값과 약정 사본을 비교한다.
        assertThat(count("SELECT COUNT(*) FROM work_assignment a JOIN application app ON app.id=a.application_id"
            + " JOIN work_schedule s ON s.id=app.work_schedule_id JOIN job_posting p ON p.id=s.job_posting_id"
            + " WHERE a.id=? AND a.application_id=? AND a.agreed_terms_version=s.terms_version"
            + " AND a.agreed_work_date=s.work_date AND a.agreed_time_zone=p.time_zone"
            + " AND a.agreed_work_location=p.work_location AND a.agreed_latitude=p.latitude"
            + " AND a.agreed_longitude=p.longitude AND a.agreed_crop_code=p.crop_code"
            + " AND (a.agreed_work_type_code <=> p.work_type_code) AND a.agreed_work_group_id=p.work_group_id"
            + " AND a.agreed_start_at=s.planned_start_at AND a.agreed_end_at=s.planned_end_at"
            + " AND a.agreed_break_start_at=s.break_start_at AND a.agreed_break_end_at=s.break_end_at"
            + " AND a.agreed_daily_wage=p.default_daily_wage AND a.confirmed_at_utc IS NOT NULL"
            + " AND a.confirmed_at=a.confirmed_at_utc AND a.completed_at_utc IS NULL AND a.completed_by IS NULL",
            assignment,app)).isEqualTo(1);
        assertSelectedNotification(app,worker.getId(),1);
    }

    @Test void repeatedSelectionReturnsOriginalAgreementAfterPostingAndScheduleChange() throws Exception {
        long app=apply(login(worker)); var owner=login(employer);
        var first=select(owner,app,1); assertThat(first.statusCode()).isEqualTo(201);
        var saved=jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id");
        jdbc.update("UPDATE job_posting SET default_daily_wage=150000,work_location='변경된 가상 주소' WHERE id=?",posting);
        jdbc.update("UPDATE work_schedule SET terms_version=2,status='CLOSED',planned_end_at=DATE_ADD(planned_end_at,INTERVAL 1 HOUR) WHERE id=?",schedule);
        var replay=select(owner,app,2);
        assertThat(replay.statusCode()).isEqualTo(200); sameBody(replay,first);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id")).isEqualTo(saved);
        assertThat(count("SELECT COUNT(*) FROM work_assignment")).isEqualTo(1);
        assertSelectedNotification(app,worker.getId(),1);
    }

    @Test void mysqlUniqueConstraintRejectsAnotherAssignmentForSameApplication() throws Exception {
        long app=apply(login(worker)); assertThat(select(login(employer),app,1).statusCode()).isEqualTo(201);
        var saved=jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id");
        String columns="application_id,confirmed_at,agreed_crop_code,agreed_work_type_code,agreed_start_at,agreed_end_at,"
            + "agreed_break_start_at,agreed_break_end_at,agreed_daily_wage,agreed_work_location,agreed_work_date,"
            + "agreed_time_zone,confirmed_at_utc,agreed_terms_version,agreed_latitude,agreed_longitude,agreed_work_group_id";
        assertThatThrownBy(() -> jdbc.update("INSERT INTO work_assignment ("+columns+") SELECT "+columns
            + " FROM work_assignment WHERE application_id=?",app))
            .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_assignment_application");
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id")).isEqualTo(saved);
        assertSelectedNotification(app,worker.getId(),1);
    }

    @Test void existingConfirmedAssignmentBlocksAnotherCurrentRoundForSameWorker() throws Exception {
        long old=apply(login(worker));var owner=login(employer);
        assertThat(select(owner,old,1).statusCode()).isEqualTo(201);
        var saved=jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id");
        // 일반 재지원 API는 확정 근무를 먼저 막는다. 과거 데이터의 유효한 확정 근무가
        // 남은 경우에도 선정의 실제 findBlockingAssignment SQL이 중복을 막는지 별도 fixture로 확인한다.
        jdbc.update("UPDATE application SET is_current=0 WHERE id=?",old);
        long current=insert("INSERT INTO application (worker_id,work_schedule_id,status,application_round,applied_terms_version,is_current)"
            + " VALUES (?,?,'PENDING',2,1,1)",worker.getId(),schedule);
        error(select(owner,current,1),409,"ALREADY_CONFIRMED");
        assertPending(current);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id")).isEqualTo(saved);
        assertSelectedNotification(current,worker.getId(),0);
    }

    @Test void lastPlaceRejectsSecondApplicantWithoutChangingPendingState() throws Exception {
        jdbc.update("UPDATE job_posting SET default_headcount=1 WHERE id=?",posting);
        long first=apply(login(worker)); var secondWorker=account(MemberRole.WORKER); long second=apply(login(secondWorker));
        var owner=login(employer);
        assertThat(select(owner,first,1).statusCode()).isEqualTo(201);
        error(select(owner,second,1),409,"CAPACITY_FULL");
        assertThat(count("SELECT COUNT(*) FROM work_assignment")).isEqualTo(1);
        assertPending(second); assertSelectedNotification(first,worker.getId(),1);
        assertSelectedNotification(second,secondWorker.getId(),0);
    }

    @ParameterizedTest
    @ValueSource(booleans={true,false})
    @Timeout(45)
    void simultaneousEmployerSessionsCreateOneAssignment(boolean sameApplication) throws Exception {
        jdbc.update("UPDATE job_posting SET default_headcount=1 WHERE id=?",posting);
        long first=apply(login(worker));
        long second=sameApplication?first:apply(login(account(MemberRole.WORKER)));
        var a=login(employer); var b=login(employer);
        var ready=new CountDownLatch(2); var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(() -> {ready.countDown(); if(!start.await(10,TimeUnit.SECONDS)) throw new AssertionError("start timeout");
                return select(a,first,1);});
            var two=pool.submit(() -> {ready.countDown(); if(!start.await(10,TimeUnit.SECONDS)) throw new AssertionError("start timeout");
                return select(b,second,1);});
            try {
                assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue(); start.countDown();
                var r1=one.get(20,TimeUnit.SECONDS); var r2=two.get(20,TimeUnit.SECONDS);
                assertThat(List.of(r1.statusCode(),r2.statusCode())).containsExactlyInAnyOrder(201,sameApplication?200:409);
                if(sameApplication) sameBody(r1,r2);
                else {
                    error(r1.statusCode()==409?r1:r2,409,"CAPACITY_FULL");
                    assertPending(r1.statusCode()==409?first:second);
                }
            } finally {start.countDown();one.cancel(true);two.cancel(true);pool.shutdownNow();}
        }
        assertThat(count("SELECT COUNT(*) FROM work_assignment")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application WHERE status='SELECTED'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='SELECTED'")).isEqualTo(1);
    }

    @Test void changedConditionsRequireWorkerConfirmationBeforeSelection() throws Exception {
        var applicant=login(worker);long app=apply(applicant);var owner=login(employer);
        jdbc.update("UPDATE work_schedule SET terms_version=2,planned_end_at=DATE_ADD(planned_end_at,INTERVAL 1 HOUR) WHERE id=?",schedule);
        error(select(owner,app,1),409,"TERMS_VERSION_CONFLICT");
        error(select(owner,app,2),409,"CONDITION_RECONFIRMATION_REQUIRED");
        assertNoAssignments(app);
        error(confirm(applicant,app,1),409,"TERMS_VERSION_CONFLICT");
        assertThat(count("SELECT COUNT(*) FROM application_condition_acknowledgement")).isZero();
        var confirmation=confirm(applicant,app,2);
        assertThat(confirmation.statusCode()).as(confirmation.body()).isEqualTo(200);
        assertThat(JsonPath.<Boolean>read(confirmation.body(),"$.conditionConfirmation.latestTermsConfirmed")).isTrue();
        assertThat(JsonPath.<String>read(confirmation.body(),"$.conditionConfirmation.source")).isEqualTo("RECONFIRMATION");
        var ack=jdbc.queryForList("SELECT * FROM application_condition_acknowledgement ORDER BY id");
        var repeated=confirm(applicant,app,2);assertThat(repeated.statusCode()).isEqualTo(200);sameBody(repeated,confirmation);
        assertThat(jdbc.queryForList("SELECT * FROM application_condition_acknowledgement ORDER BY id")).isEqualTo(ack);
        String payload=jdbc.queryForObject("SELECT conditions_payload FROM application_condition_acknowledgement WHERE application_id=?",String.class,app);
        assertThat(((Number)JsonPath.read(payload,"$.termsVersion")).intValue()).isEqualTo(2);
        assertThat(JsonPath.<String>read(payload,"$.plannedEndAt"))
            .isEqualTo(jdbc.queryForObject("SELECT planned_end_at FROM work_schedule WHERE id=?",
                (rows,n)->rows.getObject(1,java.time.LocalDateTime.class).toString(),schedule));
        assertThat(select(owner,app,2).statusCode()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=? AND agreed_terms_version=2",app)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND applied_terms_version=1",app)).isEqualTo(1);
        error(confirm(applicant,app,2),409,"APPLICATION_NOT_PENDING");
    }

    @Test void initialMatchingVersionNeedsNoAdditionalAcknowledgement() throws Exception {
        var applicant=login(worker);long app=apply(applicant);
        var confirmation=confirm(applicant,app,1);
        assertThat(confirmation.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(confirmation.body(),"$.conditionConfirmation.source")).isEqualTo("INITIAL_APPLICATION");
        assertThat(JsonPath.<Boolean>read(confirmation.body(),"$.conditionConfirmation.latestTermsConfirmed")).isTrue();
        assertThat(count("SELECT COUNT(*) FROM application_condition_acknowledgement")).isZero();
        assertThat(select(login(employer),app,1).statusCode()).isEqualTo(201);
    }

    @Test void anotherVersionRequiresNewAcknowledgementAndPreservesOlderSnapshot() throws Exception {
        var applicant=login(worker);long app=apply(applicant);var owner=login(employer);
        jdbc.update("UPDATE work_schedule SET terms_version=2 WHERE id=?",schedule);
        assertThat(confirm(applicant,app,2).statusCode()).isEqualTo(200);
        var old=jdbc.queryForMap("SELECT * FROM application_condition_acknowledgement WHERE application_id=? AND terms_version=2",app);
        jdbc.update("UPDATE work_schedule SET terms_version=3 WHERE id=?",schedule);
        error(select(owner,app,3),409,"CONDITION_RECONFIRMATION_REQUIRED"); assertNoAssignments(app);
        assertThat(confirm(applicant,app,3).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForMap("SELECT * FROM application_condition_acknowledgement WHERE application_id=? AND terms_version=2",app)).isEqualTo(old);
        assertThat(count("SELECT COUNT(*) FROM application_condition_acknowledgement WHERE application_id=?",app)).isEqualTo(2);
        assertThat(select(owner,app,3).statusCode()).isEqualTo(201);
    }

    @Test void acknowledgementUniqueConstraintPreservesFirstConfirmation() throws Exception {
        var applicant=login(worker);long app=apply(applicant);
        jdbc.update("UPDATE work_schedule SET terms_version=2 WHERE id=?",schedule);
        assertThat(confirm(applicant,app,2).statusCode()).isEqualTo(200);
        var saved=jdbc.queryForList("SELECT * FROM application_condition_acknowledgement");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO application_condition_acknowledgement"
            + " (application_id,terms_version,acknowledged_at_utc,conditions_payload)"
            + " SELECT application_id,terms_version,acknowledged_at_utc,conditions_payload"
            + " FROM application_condition_acknowledgement WHERE application_id=?",app))
            .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_application_acknowledgement_version");
        assertThat(jdbc.queryForList("SELECT * FROM application_condition_acknowledgement")).isEqualTo(saved);
    }

    @Test void selectedWorkerCannotWithdrawAndOriginalReceiptRemainsUnchanged() throws Exception {
        var applicant=login(worker);long app=apply(applicant);
        assertThat(select(login(employer),app,1).statusCode()).isEqualTo(201);
        var assignments=jdbc.queryForList("SELECT * FROM work_assignment");
        var receipts=jdbc.queryForList("SELECT * FROM application_receipt");
        var preview=applicant.get(withdrawal(app));assertThat(preview.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Boolean>read(preview.body(),"$.canWithdraw")).isFalse();
        assertThat(JsonPath.<String>read(preview.body(),"$.unavailableReason")).isEqualTo("APPLICATION_ALREADY_SELECTED");
        error(post(applicant,withdrawal(app),""),409,"APPLICATION_ALREADY_SELECTED");
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(assignments);
        assertThat(jdbc.queryForList("SELECT * FROM application_receipt")).isEqualTo(receipts);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='SELECTED'",app)).isEqualTo(1);
    }

    @Test void selectionRequiresCsrfEmployerRoleAndPostingOwnership() throws Exception {
        long app=apply(login(worker));var owner=login(employer);
        assertThat(owner.post(selection(posting,schedule,app),"application/json",version(1),null).statusCode()).isEqualTo(403);
        assertThat(select(login(worker),app,1).statusCode()).isEqualTo(403);
        error(select(login(account(MemberRole.EMPLOYER)),app,1),404,"JOB_POSTING_NOT_FOUND");
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);
        assertThat(select(anonymous,app,1).statusCode()).isEqualTo(401);
        assertNoAssignments(app);
    }

    @Test void confirmationRequiresCsrfWorkerRoleAndApplicationOwnership() throws Exception {
        var applicant=login(worker);long app=apply(applicant);
        jdbc.update("UPDATE work_schedule SET terms_version=2 WHERE id=?",schedule);
        assertThat(applicant.post(confirmation(app),"application/json",version(2),null).statusCode()).isEqualTo(403);
        error(confirm(login(account(MemberRole.WORKER)),app,2),404,"APPLICATION_NOT_FOUND");
        assertThat(confirm(login(employer),app,2).statusCode()).isEqualTo(403);
        assertThat(count("SELECT COUNT(*) FROM application_condition_acknowledgement")).isZero();
        assertNoAssignments(app);
    }

    @ParameterizedTest
    @ValueSource(strings={"posting","schedule","application"})
    void mismatchedScopeCannotSelectAnotherApplication(String scope) throws Exception {
        long app=apply(login(worker));var owner=login(employer);
        long p=scope.equals("posting")?posting+1000000:posting;
        long s=scope.equals("schedule")?otherSchedule:schedule;
        long a=scope.equals("application")?app+1000000:app;
        error(post(owner,selection(p,s,a),version(1)),404,scope.equals("posting")?"JOB_POSTING_NOT_FOUND":"APPLICATION_NOT_FOUND");
        assertNoAssignments(app);
    }

    @ParameterizedTest
    @ValueSource(strings={"CLOSED","REMOVED"})
    void unavailableRecruitmentRejectsNewSelection(String state) throws Exception {
        long app=apply(login(worker));jdbc.update("UPDATE work_schedule SET status=? WHERE id=?",state,schedule);
        error(select(login(employer),app,1),409,"SELECTION_NOT_ALLOWED");assertNoAssignments(app);
    }

    @Test void pausedRecruitmentStillAllowsSelectionOfExistingPendingApplicant() throws Exception {
        long app=apply(login(worker));jdbc.update("UPDATE work_schedule SET status='PAUSED' WHERE id=?",schedule);
        assertThat(select(login(employer),app,1).statusCode()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=?",app)).isEqualTo(1);
    }

    @Test void withdrawnAndPastRoundsCannotBeNewlySelected() throws Exception {
        var applicant=login(worker);long old=apply(applicant);var owner=login(employer);
        assertThat(post(applicant,withdrawal(old),"").statusCode()).isEqualTo(200);
        error(select(owner,old,1),409,"APPLICATION_NOT_PENDING");
        long current=apply(applicant);
        error(select(owner,old,1),409,"APPLICATION_NOT_PENDING");
        assertThat(select(owner,current,1).statusCode()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=?",old)).isZero();
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=0 AND not_selected_reason_code='WORKER_WITHDRAWN'",old)).isEqualTo(1);
    }

    @Test void startedScheduleRejectsSelectionAndConditionConfirmation() throws Exception {
        var applicant=login(worker);long app=apply(applicant);
        LocalDate past=LocalDate.now(ZoneOffset.UTC).minusDays(2);
        jdbc.update("UPDATE work_schedule SET work_date=?,planned_start_at=?,planned_end_at=?,break_start_at=?,break_end_at=? WHERE id=?",
            past,past.atTime(8,0),past.atTime(17,0),past.atTime(12,0),past.atTime(13,0),schedule);
        error(select(login(employer),app,1),409,"WORK_ALREADY_STARTED");
        error(confirm(applicant,app,1),409,"WORK_ALREADY_STARTED");
        assertNoAssignments(app);assertThat(count("SELECT COUNT(*) FROM application_condition_acknowledgement")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings={"coordinates","group"})
    void incompletePostingCannotCreateAgreement(String missing) throws Exception {
        long app=apply(login(worker));
        if(missing.equals("coordinates"))jdbc.update("UPDATE job_posting SET latitude=NULL,longitude=NULL WHERE id=?",posting);
        else jdbc.update("UPDATE job_posting SET work_group_id=NULL,work_type_code='LEGACY' WHERE id=?",posting);
        error(select(login(employer),app,1),409,missing.equals("coordinates")?"WORK_LOCATION_INCOMPLETE":"WORK_GROUP_INCOMPLETE");
        assertNoAssignments(app);
    }

    private Member account(MemberRole role) {
        return members.saveAndFlush(new Member("selection-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"선정 통합 계정",role));
    }
    private FarmAuthClient login(Member member) throws Exception {
        var client=new FarmAuthClient(port);clients.add(client);
        assertThat(client.login(member.getLoginId(),PASSWORD,client.csrf()).statusCode()).isEqualTo(204);return client;
    }
    private long createSchedule(LocalDate date) {
        return insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,break_start_at,break_end_at,status,terms_version)"
            + " VALUES (?,?,?,?,?,?,'OPEN',1)",posting,date,date.atTime(8,0),date.atTime(17,0),date.atTime(12,0),date.atTime(13,0));
    }
    private long insert(String sql,Object...args) {
        var keys=new GeneratedKeyHolder();jdbc.update(connection -> {
            var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);
            for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);return statement;
        },keys);return java.util.Objects.requireNonNull(keys.getKey()).longValue();
    }
    private long apply(FarmAuthClient client) throws Exception {
        String body=json(Map.of("schedules",List.of(Map.of("workScheduleId",schedule,"termsVersion",1))));
        var response=client.post("/api/job-postings/"+posting+"/applications","application/json",body,client.csrf(),
            Map.of("Idempotency-Key",UUID.randomUUID().toString()));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return number(response,"$.applications[0].applicationId");
    }
    private static String selection(long p,long s,long a) {return "/api/job-postings/"+p+"/schedules/"+s+"/applications/"+a+"/selection";}
    private static String confirmation(long id) {return "/api/me/applications/"+id+"/condition-confirmation";}
    private static String withdrawal(long id) {return "/api/me/applications/"+id+"/withdrawal";}
    private static String version(int v) {return json(Map.of("termsVersion",v));}
    private HttpResponse<String> post(FarmAuthClient client,String path,String body) throws Exception {
        return client.post(path,"application/json",body,client.csrf());
    }
    private HttpResponse<String> select(FarmAuthClient client,long app,int v) throws Exception {return post(client,selection(posting,schedule,app),version(v));}
    private HttpResponse<String> confirm(FarmAuthClient client,long app,int v) throws Exception {return post(client,confirmation(app),version(v));}
    private long count(String sql,Object...args) {return jdbc.queryForObject(sql,Long.class,args);}
    private void assertPending(long app) {assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='PENDING' AND is_current=1",app)).isEqualTo(1);}
    private void assertNoAssignments(long app) {
        assertPending(app);assertThat(count("SELECT COUNT(*) FROM work_assignment")).isZero();
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='SELECTED'")).isZero();
    }
    private void assertSelectedNotification(long app,long recipient,long expected) {
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='SELECTED' AND application_id=? AND recipient_id=? AND recipient_role='WORKER'",app,recipient)).isEqualTo(expected);
    }
    private static long number(HttpResponse<String> response,String path) {return ((Number)JsonPath.read(response.body(),path)).longValue();}
    private static void sameBody(HttpResponse<String> a,HttpResponse<String> b) {
        assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));
    }
    private static void error(HttpResponse<String> response,int status,String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(JsonPath.<String>read(response.body(),"$.code")).isEqualTo(code);
    }
}
