package com.wonday.farm.application.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;

import java.net.http.HttpResponse;
import java.sql.Statement;
import java.sql.SQLException;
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
import com.wonday.farm.application.repository.ApplicationReceiptRepository;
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
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

// 실제 Security 필터·HTTP·서비스 트랜잭션·MySQL 제약을 함께 검증한다.
// 테스트 트랜잭션을 열지 않는다. 커밋된 fixture와 요청 결과는 공통 격리 리스너가 정리한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApplicationLifecycleHttpIntegrationTest extends FarmIntegrationTestSupport {
    private static final String PASSWORD = "application-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    // 일반 호출은 실제 DB로 위임한다. 아래 늦은 실패 테스트에서만 영수증 저장 오류를 주입한다.
    @MockitoSpyBean ApplicationReceiptRepository receipts;
    private final List<FarmAuthClient> clients = new ArrayList<>();
    private Member worker;
    private Member employer;
    private long posting;
    private long first;
    private long second;

    @BeforeEach void fixtures() {
        employer = account(MemberRole.EMPLOYER);
        worker = account(MemberRole.WORKER);
        posting = insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,"
            + "default_headcount,default_daily_wage,time_zone,work_group_id) VALUES (?,'지원 통합 공고','통합 검증',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST')", employer.getId());
        LocalDate future = LocalDate.now(ZoneOffset.UTC).plusDays(30);
        first = schedule(future);
        second = schedule(future.plusDays(1));
    }

    @AfterEach void closeClients() { clients.forEach(FarmAuthClient::close); }

    @Test void successfulApplicationCommitsRowsReceiptAndReplaysCanonicalOrder() throws Exception {
        var client = login(worker);
        String key = key();
        var created = apply(client, posting, key, body(first, second));
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(created.headers().firstValue("Cache-Control")).hasValue("no-store");
        var rows = jdbc.queryForList("SELECT work_schedule_id,status,application_round,is_current,applied_terms_version,"
            + "applied_at_utc FROM application WHERE worker_id=? ORDER BY work_schedule_id", worker.getId());
        assertThat(rows).hasSize(2);
        assertThat(rows.stream().map(r -> ((Number) r.get("work_schedule_id")).longValue()).toList())
            .containsExactly(first, second);
        for (var row : rows) {
            assertThat(row.get("status")).isEqualTo("PENDING");
            assertThat(((Number) row.get("application_round")).intValue()).isEqualTo(1);
            assertThat(((Number) row.get("applied_terms_version")).intValue()).isEqualTo(1);
            assertThat(row.get("applied_at_utc")).isNotNull();
        }
        assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND is_current=1",worker.getId())).isEqualTo(2);
        String stored = jdbc.queryForObject("SELECT response_payload FROM application_receipt WHERE worker_id=? AND request_key=?",
            String.class, worker.getId(), key);
        assertThat(JsonPath.<Object>read(stored,"$")).isEqualTo(JsonPath.<Object>read(created.body(),"$"));
        var replay = apply(client, posting, key, body(second, first));
        assertThat(replay.statusCode()).isEqualTo(200);
        assertSameBody(replay, created);
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='APPLICATION_RECEIVED'")).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings={"schedule","terms","posting"})
    void sameKeyWithDifferentContentIsConflictWithoutMutation(String change) throws Exception {
        var client=login(worker); String key=key();
        var original=apply(client,posting,key,body(first));
        assertThat(original.statusCode()).isEqualTo(201);
        long target=change.equals("posting") ? posting+1000000 : posting;
        String request=change.equals("terms") ? versioned(first,2) : body(second);
        var rejected=apply(client,target,key,request);
        error(rejected,409,"IDEMPOTENCY_KEY_CONFLICT");
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
        assertSameBody(apply(client,posting,key,body(first)),original);
    }

    @Test void pendingApplicationRejectsNewKeyWithoutAnotherRoundOrReceipt() throws Exception {
        var client=login(worker);
        assertThat(apply(client,posting,key(),body(first)).statusCode()).isEqualTo(201);
        error(apply(client,posting,key(),body(first)),409,"ALREADY_APPLIED");
        assertThat(count("SELECT COUNT(*) FROM application WHERE application_round=1 AND is_current=1")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
    }

    @Test void withdrawalReplaySurvivesReapplicationAndPreservesOriginalRound() throws Exception {
        var client=login(worker); String originalKey=key();
        var original=apply(client,posting,originalKey,body(first));
        assertThat(original.statusCode()).isEqualTo(201);
        long oldId=applicationId(original);
        var preview=client.get(withdrawal(oldId));
        assertThat(preview.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Boolean>read(preview.body(),"$.canWithdraw")).isTrue();
        var withdrawn=withdraw(client,oldId);
        assertThat(withdrawn.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(withdrawn.body(),"$.status")).isEqualTo("WITHDRAWN");
        var old=jdbc.queryForMap("SELECT status,not_selected_reason_code,is_current,application_round FROM application WHERE id=?",oldId);
        assertThat(old.get("status")).isEqualTo("NOT_SELECTED");
        assertThat(old.get("not_selected_reason_code")).isEqualTo("WORKER_WITHDRAWN");
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=1",oldId)).isEqualTo(1);
        assertSameBody(withdraw(client,oldId),withdrawn);
        var reapplied=apply(client,posting,key(),body(first));
        assertThat(reapplied.statusCode()).isEqualTo(201);
        long newId=applicationId(reapplied);
        assertThat(newId).isNotEqualTo(oldId);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=0 AND application_round=1"
            + " AND status='NOT_SELECTED' AND not_selected_reason_code='WORKER_WITHDRAWN'",oldId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=1 AND application_round=2"
            + " AND status='PENDING' AND not_selected_reason_code IS NULL",newId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND work_schedule_id=? AND is_current=1",worker.getId(),first)).isEqualTo(1);
        // 과거 회차 영수증은 현재 회차를 바꾸지 않고 최초 결과만 재생한다.
        assertSameBody(withdraw(client,oldId),withdrawn);
        var replay=apply(client,posting,originalKey,body(first));
        assertThat(replay.statusCode()).isEqualTo(200);
        assertSameBody(replay,original);
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='APPLICATION_RECEIVED'")).isEqualTo(2);
    }

    @Test void sameRequestKeyBelongsToWorkerRatherThanGlobalNamespace() throws Exception {
        var a=login(worker); var other=account(MemberRole.WORKER); var b=login(other); String key=key();
        assertThat(apply(a,posting,key,body(first)).statusCode()).isEqualTo(201);
        assertThat(apply(b,posting,key,body(first)).statusCode()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM application_receipt WHERE request_key=?",key)).isEqualTo(2);
        assertThat(count("SELECT COUNT(DISTINCT worker_id) FROM application WHERE work_schedule_id=?",first)).isEqualTo(2);
    }

    @Test void staleSecondScheduleRollsBackWholeRequestAndAllowsCorrectedRetry() throws Exception {
        var client=login(worker); String key=key();
        String invalid=json(Map.of("schedules",List.of(item(first,1),item(second,2))));
        error(apply(client,posting,key,invalid),409,"SCHEDULE_TERMS_CHANGED");
        assertThat(count("SELECT COUNT(*) FROM application")).isZero();
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isZero();
        assertThat(count("SELECT COUNT(*) FROM farm_notification")).isZero();
        assertThat(apply(client,posting,key,body(first,second)).statusCode()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
    }

    @Test void failedMultiDateReapplicationKeepsWithdrawnRoundCurrent() throws Exception {
        var client=login(worker);
        var original=apply(client,posting,key(),body(first));
        assertThat(original.statusCode()).isEqualTo(201);
        long id=applicationId(original);
        assertThat(withdraw(client,id).statusCode()).isEqualTo(200);
        error(apply(client,posting,key(),json(Map.of("schedules",List.of(item(first,1),item(second,2))))),409,"SCHEDULE_TERMS_CHANGED");
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=1 AND application_round=1"
            + " AND not_selected_reason_code='WORKER_WITHDRAWN'",id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(2);
    }

    @Test void receiptFailureRollsBackRetiredRoundNewRowsAndNotifications() throws Exception {
        var client=login(worker); var original=apply(client,posting,key(),body(first));
        assertThat(original.statusCode()).isEqualTo(201); long id=applicationId(original);
        assertThat(withdraw(client,id).statusCode()).isEqualTo(200);
        var before=jdbc.queryForList("SELECT * FROM application ORDER BY id");
        // retired 회차와 새 지원을 실제 flush한 뒤, 마지막 영수증 저장에서 실패시킨다.
        // 모든 저장소의 정상 호출은 실제 MySQL로 전달되며 실패 주입만 이 테스트에 한정된다.
        doThrow(new DataIntegrityViolationException("simulated application receipt failure"))
            .when(receipts).saveAndFlush(org.mockito.ArgumentMatchers.any());
        error(apply(client,posting,key(),body(first,second)),409,"APPLICATION_CONFLICT");
        assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(before);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='APPLICATION_RECEIVED'")).isEqualTo(1);
    }

    @Test void replayDoesNotReevaluateClosedScheduleOrChangedTerms() throws Exception {
        var client=login(worker); String key=key();
        var original=apply(client,posting,key,body(first));
        assertThat(original.statusCode()).isEqualTo(201);
        jdbc.update("UPDATE work_schedule SET status='CLOSED',terms_version=terms_version+1 WHERE id=?",first);
        var replay=apply(client,posting,key,body(first));
        assertThat(replay.statusCode()).isEqualTo(200); assertSameBody(replay,original);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
    }

    @Test void csrfAndOwnershipChecksPreventApplicationAndWithdrawalWrites() throws Exception {
        var client=login(worker);
        var missing=client.post(applications(posting),"application/json",body(first),null,Map.of("Idempotency-Key",key()));
        assertThat(missing.statusCode()).isEqualTo(403);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isZero();
        var created=apply(client,posting,key(),body(first));
        assertThat(created.statusCode()).isEqualTo(201); long id=applicationId(created);
        assertThat(client.post(withdrawal(id),"application/json","",null).statusCode()).isEqualTo(403);
        var other=login(account(MemberRole.WORKER));
        error(other.get(withdrawal(id)),404,"APPLICATION_NOT_FOUND");
        error(withdraw(other,id),404,"APPLICATION_NOT_FOUND");
        var owner=login(employer);
        assertThat(apply(owner,posting,key(),body(second)).statusCode()).isEqualTo(403);
        assertThat(withdraw(owner,id).statusCode()).isEqualTo(403);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='PENDING'",id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
    }

    @Test void startedScheduleRejectsWithdrawalWithoutReceiptOrStateChange() throws Exception {
        var client=login(worker); var created=apply(client,posting,key(),body(first));
        assertThat(created.statusCode()).isEqualTo(201); long id=applicationId(created);
        LocalDate past=LocalDate.now(ZoneOffset.UTC).minusDays(2);
        jdbc.update("UPDATE work_schedule SET work_date=?,planned_start_at=?,planned_end_at=? WHERE id=?",
            past,past.atTime(8,0),past.atTime(17,0),first);
        error(withdraw(client,id),409,"SCHEDULE_STARTED");
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='PENDING'",id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings={"current","round","receipt","withdrawalReason"})
    void mysqlRejectsInvalidDuplicatesAndReasonWithoutDamagingSavedRows(String constraint) throws Exception {
        var client=login(worker); String key=key();
        var created=apply(client,posting,key,body(first));
        assertThat(created.statusCode()).isEqualTo(201); long id=applicationId(created);
        switch(constraint) {
            case "current" -> assertThatThrownBy(() -> insertApplication(2,true))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_application_current");
            case "round" -> assertThatThrownBy(() -> insertApplication(1,false))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_application_round");
            case "receipt" -> assertThatThrownBy(() -> jdbc.update("INSERT INTO application_receipt"
                + " (worker_id,request_key,job_posting_id,request_fingerprint,response_payload,created_at_utc)"
                + " SELECT worker_id,request_key,job_posting_id,request_fingerprint,response_payload,created_at_utc"
                + " FROM application_receipt WHERE worker_id=? AND request_key=?",worker.getId(),key))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_application_receipt_worker_key");
            case "withdrawalReason" -> assertThatThrownBy(() -> jdbc.update(
                "UPDATE application SET not_selected_reason_code='WORKER_WITHDRAWN' WHERE id=?",id))
                // MySQL 3819는 JdbcTemplate에서 UncategorizedSQLException으로 번역될 수 있다.
                // 번역 타입 대신 실제 CHECK 위반 코드·SQLState·제약 이름을 모두 확인한다.
                .isInstanceOfSatisfying(DataAccessException.class, failure ->
                    assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class, sql -> {
                        assertThat(sql.getErrorCode()).isEqualTo(3819);
                        assertThat(sql.getSQLState()).isEqualTo("HY000");
                        assertThat(sql.getMessage()).contains("ck_application_not_selected_reason");
                    }));
            default -> throw new AssertionError(constraint);
        }
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND is_current=1 AND status='PENDING'"
            + " AND application_round=1 AND not_selected_reason_code IS NULL",id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans={true,false})
    @Timeout(45)
    void simultaneousRequestsSerializeIntoOneCurrentApplication(boolean sameKey) throws Exception {
        // 별도 로그인 세션과 별도 HTTP 요청으로 실제 DB 요청 잠금의 경합을 만든다.
        var a=login(worker); var b=login(worker); String key=key();
        var ready=new CountDownLatch(2); var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(() -> {ready.countDown(); if(!start.await(10,TimeUnit.SECONDS)) throw new AssertionError("start timeout");
                return apply(a,posting,key,body(first));});
            var two=pool.submit(() -> {ready.countDown(); if(!start.await(10,TimeUnit.SECONDS)) throw new AssertionError("start timeout");
                return apply(b,posting,sameKey?key:key(),body(first));});
            try {
                assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue(); start.countDown();
                var r1=one.get(20,TimeUnit.SECONDS); var r2=two.get(20,TimeUnit.SECONDS);
                assertThat(List.of(r1.statusCode(),r2.statusCode())).containsExactlyInAnyOrder(201,sameKey?200:409);
                if(sameKey) assertSameBody(r1,r2);
                else error(r1.statusCode()==409?r1:r2,409,"ALREADY_APPLIED");
            } finally { start.countDown(); one.cancel(true); two.cancel(true); pool.shutdownNow(); }
        }
        assertThat(count("SELECT COUNT(*) FROM application WHERE worker_id=? AND work_schedule_id=? AND is_current=1",
            worker.getId(),first)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_receipt")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='APPLICATION_RECEIVED'")).isEqualTo(1);
    }

    private Member account(MemberRole role) {
        return members.saveAndFlush(new Member("app-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"지원 통합 계정",role));
    }
    private FarmAuthClient login(Member member) throws Exception {
        var client=new FarmAuthClient(port); clients.add(client);
        assertThat(client.login(member.getLoginId(),PASSWORD,client.csrf()).statusCode()).isEqualTo(204);
        return client;
    }
    private long schedule(LocalDate date) {
        return insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,status,terms_version)"
            + " VALUES (?,?,?,?,'OPEN',1)",posting,date,date.atTime(8,0),date.atTime(17,0));
    }
    private long insert(String sql,Object...args) {
        var keys=new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);
            for(int i=0;i<args.length;i++) statement.setObject(i+1,args[i]);
            return statement;
        },keys);
        return java.util.Objects.requireNonNull(keys.getKey()).longValue();
    }
    private void insertApplication(int round,boolean current) {
        jdbc.update("INSERT INTO application (worker_id,work_schedule_id,status,application_round,applied_terms_version,is_current)"
            + " VALUES (?,?,'PENDING',?,1,?)",worker.getId(),first,round,current);
    }
    private long count(String sql,Object...args) { return jdbc.queryForObject(sql,Long.class,args); }
    private static String key() { return UUID.randomUUID().toString(); }
    private static String applications(long id) { return "/api/job-postings/"+id+"/applications"; }
    private static String withdrawal(long id) { return "/api/me/applications/"+id+"/withdrawal"; }
    private static Map<String,Object> item(long id,int version) { return Map.of("workScheduleId",id,"termsVersion",version); }
    private static String versioned(long id,int version) { return json(Map.of("schedules",List.of(item(id,version)))); }
    private static String body(long...ids) {
        var schedules=new ArrayList<Map<String,Object>>(); for(long id:ids) schedules.add(item(id,1));
        return json(Map.of("schedules",schedules));
    }
    private HttpResponse<String> apply(FarmAuthClient client,long postingId,String key,String body) throws Exception {
        return client.post(applications(postingId),"application/json",body,client.csrf(),Map.of("Idempotency-Key",key));
    }
    private HttpResponse<String> withdraw(FarmAuthClient client,long id) throws Exception {
        return client.post(withdrawal(id),"application/json","",client.csrf());
    }
    private static long applicationId(HttpResponse<String> response) {
        return ((Number)JsonPath.read(response.body(),"$.applications[0].applicationId")).longValue();
    }
    private static void assertSameBody(HttpResponse<String> a,HttpResponse<String> b) {
        assertThat(a.statusCode()).isBetween(200,201);
        assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));
    }
    private static void error(HttpResponse<String> response,int status,String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(JsonPath.<String>read(response.body(),"$.code")).isEqualTo(code);
    }
}
