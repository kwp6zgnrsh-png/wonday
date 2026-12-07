package com.wonday.farm.change.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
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

// 실제 HTTP와 전용 MySQL로 변경 원본·보험 피드·알림을 확인한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+WorkCancellationHttpIntegrationTest.TOKEN)
class WorkCancellationHttpIntegrationTest extends FarmIntegrationTestSupport {
    // 공개된 테스트 전용 토큰이며 운영 설정·외부 보험 서버를 사용하지 않는다.
    static final String TOKEN="work-cancellation-integration-only-token";
    private static final String PASSWORD="cancellation-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    // 정상 호출은 실제 저장소로 위임한다. 늦은 실패 롤백 테스트 한 건만 오류를 주입한다.
    @MockitoSpyBean WorkChangeVersionRepository versions;
    private final List<FarmAuthClient> clients=new ArrayList<>();
    private Member employer;
    private Member worker;
    private long posting;
    private long schedule;
    private long application;
    private long assignment;
    private FarmAuthClient owner;

    @BeforeEach void fixtures() throws Exception {
        employer=account(MemberRole.EMPLOYER);worker=account(MemberRole.WORKER);
        posting=insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,default_headcount,"
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'취소 통합 공고','변경 피드 검증',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(30));owner=login(employer);
        long[] confirmed=applyAndSelect(login(worker),schedule);application=confirmed[0];assignment=confirmed[1];
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}

    @Test void cancellationCommitsMatchingChangeVersionStreamNotificationAndHttpFeed() throws Exception {
        var original=jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id");
        var result=cancel(owner,assignment,weather("  강풍으로 취소  "));
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(JsonPath.<String>read(result.body(),"$.changeType")).isEqualTo("CANCELLED");
        assertThat(JsonPath.<String>read(result.body(),"$.reasonCode")).isEqualTo("WEATHER");
        assertThat(JsonPath.<String>read(result.body(),"$.weatherReasonCode")).isEqualTo("WIND");
        assertThat(JsonPath.<String>read(result.body(),"$.reasonDetail")).isEqualTo("강풍으로 취소");
        assertThat(JsonPath.<String>read(result.body(),"$.sourceVersion")).isEqualTo("1");
        long change=number(result,"$.changeId");
        assertThat(count("SELECT COUNT(*) FROM work_change c JOIN work_change_version v ON v.change_id=c.id"
            + " JOIN work_assignment a ON a.id=c.assignment_id WHERE c.id=? AND c.assignment_id=? AND c.actor_id=?"
            + " AND c.change_type='CANCELLED' AND c.source_version=1 AND c.reason_code='WEATHER' AND c.weather_reason_code='WIND'"
            + " AND c.reason_detail='강풍으로 취소' AND c.effective_at=c.recorded_at AND c.updated_at=c.recorded_at"
            + " AND v.worker_id=? AND v.assignment_id=c.assignment_id AND v.source_version=c.source_version"
            + " AND v.sequence_no=1 AND v.change_type=c.change_type AND v.reason_code=c.reason_code"
            + " AND v.weather_reason_code=c.weather_reason_code AND v.reason_detail=c.reason_detail"
            + " AND v.event_time_zone=a.agreed_time_zone AND v.effective_at=c.effective_at"
            + " AND v.recorded_at=c.recorded_at AND v.updated_at=c.updated_at",change,assignment,employer.getId(),worker.getId())).isEqualTo(1);
        assertOneEvent();
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED' AND recipient_id=?"
            + " AND recipient_role='WORKER' AND application_id=? AND event_key=? AND job_posting_id=? AND work_schedule_id=?"
            + " AND title='취소 통합 공고' AND worker_name IS NULL AND work_date=(SELECT agreed_work_date FROM work_assignment WHERE id=?)",
            worker.getId(),application,"change:"+change,posting,schedule,assignment)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id")).isEqualTo(original);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='SELECTED' AND is_current=1",application)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE id=? AND status='OPEN'",schedule)).isEqualTo(1);
        var feed=feed(worker.getId(),null,100);assertThat(feed.statusCode()).as(feed.body()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(feed.body(),"$.items")).hasSize(1);
        assertThat(JsonPath.<Object>read(feed.body(),"$.items[0]")).isEqualTo(JsonPath.<Object>read(result.body(),"$"));
        assertThat(JsonPath.<Boolean>read(feed.body(),"$.hasMore")).isFalse();
    }

    @Test void normalizedReplayKeepsOriginalRowsSequenceAndNoNewFeedItems() throws Exception {
        var first=cancel(owner,assignment,weather("  같은 내용  "));assertThat(first.statusCode()).isEqualTo(200);
        var initialFeed=feed(worker.getId(),null,100);assertThat(initialFeed.statusCode()).isEqualTo(200);
        String cursor=JsonPath.read(initialFeed.body(),"$.nextCursor");
        var saved=events();
        var replay=cancel(owner,assignment,weather("같은 내용"));assertThat(replay.statusCode()).isEqualTo(200);sameBody(first,replay);
        assertThat(events()).isEqualTo(saved);assertOneEvent();
        var next=feed(worker.getId(),cursor,100);assertThat(next.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(next.body(),"$.items")).isEmpty();
        assertThat(JsonPath.<String>read(next.body(),"$.nextCursor")).isEqualTo(cursor);
    }

    @ParameterizedTest @ValueSource(strings={"reason","weather","detail"})
    void changedReplayContentIsConflictAndDoesNotRewriteEvent(String changed) throws Exception {
        assertThat(cancel(owner,assignment,weather("원본")).statusCode()).isEqualTo(200);var saved=events();
        String body=switch(changed) {
            case "reason" -> json(Map.of("reasonCode","OTHER","reasonDetail","원본"));
            case "weather" -> json(Map.of("reasonCode","WEATHER","weatherReasonCode","RAIN","reasonDetail","원본"));
            case "detail" -> weather("다른 설명");default -> throw new AssertionError(changed);
        };
        error(cancel(owner,assignment,body),409,"CANCELLATION_REASON_CONFLICT");assertThat(events()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missingReason","unknownReason","missingWeather","unexpectedWeather","unknownWeather","tooLong","numeric"})
    void invalidReasonCannotCreateAnyChangeOrStream(String invalid) throws Exception {
        String body=switch(invalid) {
            case "missingReason" -> "{}";
            case "unknownReason" -> json(Map.of("reasonCode","UNKNOWN"));
            case "missingWeather" -> json(Map.of("reasonCode","WEATHER"));
            case "unexpectedWeather" -> json(Map.of("reasonCode","OTHER","weatherReasonCode","RAIN"));
            case "unknownWeather" -> json(Map.of("reasonCode","WEATHER","weatherReasonCode","SNOW"));
            case "tooLong" -> weather("가".repeat(501));
            case "numeric" -> json(Map.of("reasonCode",1));default -> throw new AssertionError(invalid);
        };
        var original=jdbc.queryForList("SELECT * FROM work_assignment");
        error(cancel(owner,assignment,body),400,"INVALID_REQUEST");assertNoEvents();
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(original);
    }

    @Test void unicodeBoundaryAndNullWeatherReasonAreStoredWithoutLoss() throws Exception {
        String detail="😀".repeat(500);
        var result=cancel(owner,assignment,json(Map.of("reasonCode","OTHER","reasonDetail","  "+detail+"  ")));
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(JsonPath.<String>read(result.body(),"$.reasonDetail")).isEqualTo(detail);
        assertThat(JsonPath.<Object>read(result.body(),"$.weatherReasonCode")).isNull();
        assertThat(jdbc.queryForObject("SELECT reason_detail FROM work_change WHERE assignment_id=?",String.class,assignment)).isEqualTo(detail);
        assertOneEvent();
    }

    @Test void csrfRoleAndOwnershipRejectionsPreserveAgreementAndEmitNothing() throws Exception {
        var before=jdbc.queryForList("SELECT * FROM work_assignment");
        assertThat(owner.post(cancellation(assignment),"application/json",weather("권한 검증"),null).statusCode()).isEqualTo(403);
        assertThat(cancel(login(worker),assignment,weather("권한 검증")).statusCode()).isEqualTo(403);
        error(cancel(login(account(MemberRole.EMPLOYER)),assignment,weather("권한 검증")),404,"WORK_ASSIGNMENT_NOT_FOUND");
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);
        assertThat(cancel(anonymous,assignment,weather("권한 검증")).statusCode()).isEqualTo(401);
        assertNoEvents();assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings={"missing","zero","text"})
    void absentOrMalformedAssignmentCannotCreateChanges(String target) throws Exception {
        String id=switch(target){case "missing" -> Long.toString(assignment+1000000);case "zero" -> "0";case "text" -> "abc";default -> throw new AssertionError(target);};
        var response=owner.post("/api/work-assignments/"+id+"/cancellation","application/json",weather("대상 검증"),owner.csrf());
        error(response,target.equals("missing")?404:400,target.equals("missing")?"WORK_ASSIGNMENT_NOT_FOUND":"INVALID_REQUEST");assertNoEvents();
    }

    @Test void newCancellationAfterAgreedStartIsRejectedAndStreamCreationRollsBack() throws Exception {
        moveAgreementToPast();
        var before=jdbc.queryForList("SELECT * FROM work_assignment");
        error(cancel(owner,assignment,weather("시작 후")),409,"WORK_ALREADY_STARTED");assertNoEvents();
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(before);
    }

    @Test void successfulCancellationReplayStillWorksAfterAgreedStart() throws Exception {
        var first=cancel(owner,assignment,weather("동일 재요청"));assertThat(first.statusCode()).isEqualTo(200);
        var saved=events();moveAgreementToPast();
        // 시각 경계만 과거로 바꾼 fixture다. 제품 약정 변경 API가 존재한다는 뜻은 아니다.
        var replay=cancel(owner,assignment,weather("동일 재요청"));assertThat(replay.statusCode()).isEqualTo(200);
        sameBody(first,replay);assertThat(events()).isEqualTo(saved);
    }

    @Test void completedAssignmentCannotBeCancelled() throws Exception {
        // 완료 API 자체의 검증은 다음 묶음에서 수행한다. 여기서는 완료 상태의 취소 거절만 확인한다.
        jdbc.update("UPDATE work_assignment SET completed_at_utc=UTC_TIMESTAMP(6),completed_by=? WHERE id=?",employer.getId(),assignment);
        var before=jdbc.queryForList("SELECT * FROM work_assignment");
        error(cancel(owner,assignment,weather("완료 후")),409,"WORK_ALREADY_COMPLETED");assertNoEvents();
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(booleans={true,false}) @Timeout(45)
    void simultaneousCancellationCreatesOnlyOneVersionAndNotification(boolean sameContent) throws Exception {
        var a=login(employer);var b=login(employer);var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(() -> {ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");return cancel(a,assignment,weather("동시 원본"));});
            var two=pool.submit(() -> {ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");return cancel(b,assignment,weather(sameContent?"동시 원본":"다른 요청"));});
            try {
                assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();start.countDown();
                var r1=one.get(20,TimeUnit.SECONDS);var r2=two.get(20,TimeUnit.SECONDS);
                if(sameContent){assertThat(r1.statusCode()).isEqualTo(200);assertThat(r2.statusCode()).isEqualTo(200);sameBody(r1,r2);}
                else {assertThat(List.of(r1.statusCode(),r2.statusCode())).containsExactlyInAnyOrder(200,409);
                    error(r1.statusCode()==409?r1:r2,409,"CANCELLATION_REASON_CONFLICT");}
            } finally {start.countDown();one.cancel(true);two.cancel(true);pool.shutdownNow();}
        }
        assertOneEvent();
    }

    @Test void feedPagesKeepWorkerSequenceCursorAndWorkerIsolation() throws Exception {
        long nextSchedule=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));
        long[] next=applyAndSelect(login(worker),nextSchedule);
        var first=cancel(owner,assignment,weather("첫 기록"));assertThat(first.statusCode()).isEqualTo(200);
        var second=cancel(owner,next[1],weather("둘째 기록"));assertThat(second.statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForList("SELECT sequence_no FROM work_change_version WHERE worker_id=? ORDER BY sequence_no",Long.class,worker.getId())).containsExactly(1L,2L);
        assertThat(jdbc.queryForObject("SELECT last_sequence FROM insurance_change_stream WHERE worker_id=?",Long.class,worker.getId())).isEqualTo(2L);
        var page1=feed(worker.getId(),null,1);assertThat(page1.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(page1.body(),"$.items")).hasSize(1);
        assertThat(JsonPath.<Object>read(page1.body(),"$.items[0]")).isEqualTo(JsonPath.<Object>read(first.body(),"$"));
        assertThat(JsonPath.<Boolean>read(page1.body(),"$.hasMore")).isTrue();
        String cursor1=JsonPath.read(page1.body(),"$.nextCursor");
        var page2=feed(worker.getId(),cursor1,1);assertThat(page2.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(page2.body(),"$.items")).hasSize(1);
        assertThat(JsonPath.<Object>read(page2.body(),"$.items[0]")).isEqualTo(JsonPath.<Object>read(second.body(),"$"));
        assertThat(JsonPath.<Boolean>read(page2.body(),"$.hasMore")).isFalse();
        var samePage=feed(worker.getId(),cursor1,1);assertThat(samePage.statusCode()).isEqualTo(200);sameBody(samePage,page2);
        String cursor2=JsonPath.read(page2.body(),"$.nextCursor");
        var empty=feed(worker.getId(),cursor2,1);assertThat(empty.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(empty.body(),"$.items")).isEmpty();
        var other=account(MemberRole.WORKER);
        var otherPage=feed(other.getId(),null,100);assertThat(otherPage.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(otherPage.body(),"$.items")).isEmpty();
        error(feed(other.getId(),cursor1,100),400,"INVALID_CURSOR");
    }

    @Test void insuranceFeedRequiresServiceTokenRatherThanBrowserSession() throws Exception {
        assertThat(cancel(owner,assignment,weather("토큰 검증")).statusCode()).isEqualTo(200);
        error(owner.get(feedPath(worker.getId(),null,100)),401,"INVALID_SERVICE_TOKEN");
        error(owner.get(feedPath(worker.getId(),null,100),"Authorization","Bearer wrong-test-token"),401,"INVALID_SERVICE_TOKEN");
        assertThat(count("SELECT COUNT(*) FROM insurance_change_cursor")).isZero();
        var authorized=feed(worker.getId(),null,100);assertThat(authorized.statusCode()).isEqualTo(200);
        assertThat(authorized.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(authorized.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith(FarmAuthClient.SESSION_COOKIE+"="));
    }

    @ParameterizedTest @ValueSource(strings={"change","version","sequence"})
    void mysqlRejectsDuplicateChangeVersionAndWorkerSequence(String duplicate) throws Exception {
        assertThat(cancel(owner,assignment,weather("중복 검증")).statusCode()).isEqualTo(200);var saved=events();
        String sql;String name;
        if(duplicate.equals("change")) {
            String columns="assignment_id,actor_id,change_type,reason_code,weather_reason_code,reason_detail,effective_at,recorded_at,updated_at,source_version";
            sql="INSERT INTO work_change ("+columns+") SELECT "+columns+" FROM work_change";name="uq_change_assignment";
        } else {
            String columns="worker_id,change_id,source_version,sequence_no,assignment_id,change_type,reason_code,weather_reason_code,reason_detail,event_time_zone,effective_at,recorded_at,updated_at";
            String select=duplicate.equals("sequence")?columns.replace("source_version","source_version+1")
                :columns.replace("sequence_no","sequence_no+1");
            sql="INSERT INTO work_change_version ("+columns+") SELECT "+select+" FROM work_change_version";
            name=duplicate.equals("sequence")?"uq_worker_sequence":"uq_change_version";
        }
        assertThatThrownBy(() -> jdbc.update(sql)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(name);
        assertThat(events()).isEqualTo(saved);
    }

    @Test void versionStorageFailureRollsBackChangeStreamAndNotification() throws Exception {
        var original=jdbc.queryForList("SELECT * FROM work_assignment");
        // 변경 원본의 실제 saveAndFlush 이후 보험 버전 저장에서만 실패를 주입한다.
        doThrow(new DataIntegrityViolationException("simulated insurance version failure"))
            .when(versions).save(org.mockito.ArgumentMatchers.any());
        error(cancel(owner,assignment,weather("롤백 검증")),409,"WORK_STATE_CONFLICT");
        assertNoEvents();assertThat(jdbc.queryForList("SELECT * FROM work_assignment")).isEqualTo(original);
    }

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
    private void moveAgreementToPast(){LocalDate date=LocalDate.now(ZoneOffset.UTC).minusDays(2);jdbc.update("UPDATE work_assignment SET agreed_work_date=?,agreed_start_at=?,agreed_end_at=? WHERE id=?",date,date.atTime(8,0),date.atTime(17,0),assignment);}
    private static String cancellation(long id){return "/api/work-assignments/"+id+"/cancellation";}
    private static String weather(String detail){return json(Map.of("reasonCode","WEATHER","weatherReasonCode","WIND","reasonDetail",detail));}
    private HttpResponse<String> cancel(FarmAuthClient c,long id,String body)throws Exception{return c.post(cancellation(id),"application/json",body,c.csrf());}
    private static String feedPath(long worker,String cursor,int limit){return "/api/internal/insurance/workers/"+worker+"/work-changes?limit="+limit+(cursor==null?"":"&cursor="+cursor);}
    private HttpResponse<String> feed(long id,String cursor,int limit)throws Exception{
        var service=new FarmAuthClient(port);clients.add(service);return service.get(feedPath(id,cursor,limit),"Authorization","Bearer "+TOKEN);
    }
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private void assertOneEvent(){assertThat(count("SELECT COUNT(*) FROM work_change")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM work_change_version")).isEqualTo(1);assertThat(jdbc.queryForObject("SELECT last_sequence FROM insurance_change_stream WHERE worker_id=?",Long.class,worker.getId())).isEqualTo(1L);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isEqualTo(1);}
    private void assertNoEvents(){assertThat(count("SELECT COUNT(*) FROM work_change")).isZero();assertThat(count("SELECT COUNT(*) FROM work_change_version")).isZero();assertThat(count("SELECT COUNT(*) FROM insurance_change_stream")).isZero();assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isZero();}
    private List<Object> events(){return List.of(jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"),jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id"));}
    private static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    private static void sameBody(HttpResponse<String> a,HttpResponse<String> b){assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));}
    private static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(JsonPath.<String>read(r.body(),"$.code")).isEqualTo(code);}
}
