package com.wonday.farm.change.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import com.wonday.farm.insurance.repository.WorkChangeVersionRepository;
import com.wonday.farm.change.repository.WorkCancellationReceiptRepository;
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

// 실제 HTTP·Security·전용 MySQL에서 명단 확인, 요청 영수증과 업무 전체 롤백을 검증한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+WorkCancellationAllHttpIntegrationTest.TOKEN)
class WorkCancellationAllHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="work-cancellation-all-integration-only-token";
    private static final String PASSWORD="work-cancellation-all-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean(name="insuranceChangeClock") Clock changeClock;
    @MockitoBean(name="workCompletionClock") Clock completionClock;
    @MockitoBean(name="farmWonbankClock") Clock wonbankClock;
    // 정상 호출은 실제 저장소다. 롤백 시나리오만 늦은 저장 오류를 주입한다.
    @MockitoSpyBean WorkChangeVersionRepository versions;
    @MockitoSpyBean WorkCancellationReceiptRepository receipts;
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
        when(completionClock.instant()).thenAnswer(invocation -> now.get());
        when(wonbankClock.instant()).thenAnswer(invocation -> now.get());
        posting=insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,default_headcount,"
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'취소 통합 공고','변경 피드 검증',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',10,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        assignment=applyAndSelect(login(worker),schedule)[1];
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}


    @Test void previewIncludesCurrentRosterAndDoesNotWriteAnything() throws Exception {
        var mix=mixed();var saved=state();var result=preview(owner,schedule);
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(number(result,"$.confirmedCount")).isEqualTo(2);
        assertThat(number(result,"$.alreadyCancelledCount")).isEqualTo(1);
        assertThat(number(result,"$.pendingCount")).isEqualTo(1);
        assertThat(JsonPath.<String>read(result.body(),"$.targetsVersion")).matches("[0-9a-f]{64}");
        assertThat(JsonPath.<List<Object>>read(result.body(),"$.items")).hasSize(6);
        assertThat(JsonPath.<List<Number>>read(result.body(),"$.items[*].applicationId").stream().map(Number::longValue).toList()).doesNotContain(mix.historical());
        sameBody(result,preview(owner,schedule));assertThat(state()).isEqualTo(saved);
    }

    @Test void mixedRosterCommitsOnlyNewCancellationsAndPendingRejections() throws Exception {
        var mix=mixed();var agreements=jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id");
        var oldChange=jdbc.queryForList("SELECT * FROM work_change WHERE assignment_id=?",mix.cancelledAssignment());
        var oldVersion=jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id");
        var untouchedApps=jdbc.queryForList("SELECT * FROM application WHERE id IN (?,?) ORDER BY id",mix.withdrawn(),mix.historical());
        long other=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));long otherApp=apply(login(account(MemberRole.WORKER)),other);
        var otherSchedule=jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",other);
        var otherApplication=jdbc.queryForList("SELECT * FROM application WHERE id=?",otherApp);
        String version=targets(schedule),key=key();now.set(now.get().plusNanos(123456789));
        var result=all(owner,schedule,key,body(version,"전체 취소"));success(result,2,1,1);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(JsonPath.<List<Number>>read(result.body(),"$.items[*].assignmentId").stream().map(Number::longValue).toList()).containsExactly(assignment,mix.secondAssignment());
        assertThat(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id")).isEqualTo(agreements);
        assertThat(jdbc.queryForList("SELECT * FROM work_change WHERE assignment_id=?",mix.cancelledAssignment())).isEqualTo(oldChange);
        assertThat(jdbc.queryForList("SELECT * FROM work_change_version WHERE assignment_id=? ORDER BY id",mix.cancelledAssignment())).isEqualTo(oldVersion);
        assertThat(jdbc.queryForList("SELECT * FROM application WHERE id IN (?,?) ORDER BY id",mix.withdrawn(),mix.historical())).isEqualTo(untouchedApps);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='NOT_SELECTED' AND not_selected_reason_code='WORK_CANCELLED' AND is_current=1",mix.pending())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application WHERE work_schedule_id=? AND status='SELECTED'",schedule)).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM work_change WHERE reason_detail='전체 취소' AND reason_code='WEATHER' AND weather_reason_code='WIND' AND source_version=1 AND effective_at=recorded_at AND recorded_at=updated_at")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM work_change_version v JOIN work_change c ON c.id=v.change_id WHERE v.assignment_id IN (?,?) AND v.sequence_no=1 AND v.source_version=1 AND v.reason_detail=c.reason_detail AND v.updated_at=c.updated_at AND v.event_time_zone='Asia/Seoul'",assignment,mix.secondAssignment())).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED' AND work_schedule_id=?",schedule)).isEqualTo(4);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE event_key=? AND application_id=?","cancel:all:"+schedule+":"+mix.pending(),mix.pending())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM work_cancellation_receipt WHERE employer_id=? AND request_key=?",employer.getId(),key)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",other)).isEqualTo(otherSchedule);
        assertThat(jdbc.queryForList("SELECT * FROM application WHERE id=?",otherApp)).isEqualTo(otherApplication);
        var feed=feed(worker.getId(),null,100);assertThat(feed.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<Object>>read(feed.body(),"$.items")).hasSize(1);
        assertThat(number(feed,"$.items[0].assignmentId")).isEqualTo(assignment);
    }

    @ParameterizedTest @ValueSource(strings={"OPEN","PAUSED","CLOSED"})
    void supportedRecruitmentStatesBecomeClosed(String status) throws Exception {
        jdbc.update("UPDATE work_schedule SET status=? WHERE id=?",status,schedule);
        var result=all(owner,schedule,key(),body(targets(schedule),"상태 검증"));success(result,1,0,0);
        assertThat(jdbc.queryForObject("SELECT status FROM work_schedule WHERE id=?",String.class,schedule)).isEqualTo("CLOSED");
        assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",schedule)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT recruitment_closure_id FROM work_schedule WHERE id=?",Long.class,schedule)).isNull();
    }

    @Test void removedScheduleRejectsNewRequestWithoutMutation() throws Exception {
        jdbc.update("UPDATE work_schedule SET status='REMOVED' WHERE id=?",schedule);String version=targets(schedule);var saved=state();
        error(all(owner,schedule,key(),body(version,"취소 불가")),409,"RECRUITMENT_CANCELLED");assertThat(state()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"empty","pending"})
    void noConfirmedAssignmentsStillClosesAndStoresReceipt(String mode) throws Exception {
        long s=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));
        long app=mode.equals("pending")?apply(login(account(MemberRole.WORKER)),s):0;
        var changes=jdbc.queryForList("SELECT * FROM work_change");var streams=jdbc.queryForList("SELECT * FROM insurance_change_stream");
        var result=all(owner,s,key(),body(targets(s),"확정 없음"));success(result,0,0,app==0?0:1);
        assertThat(JsonPath.<List<Object>>read(result.body(),"$.items")).isEmpty();
        assertThat(jdbc.queryForList("SELECT * FROM work_change")).isEqualTo(changes);
        assertThat(jdbc.queryForList("SELECT * FROM insurance_change_stream")).isEqualTo(streams);
        assertThat(count("SELECT COUNT(*) FROM work_cancellation_receipt WHERE work_schedule_id=?",s)).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"pendingAdded","selected","individualCancelled","termsChanged"})
    void staleRosterCannotCancelAndFreshPreviewAllowsExplicitRetry(String mutation) throws Exception {
        var person=login(account(MemberRole.WORKER));long pending=apply(person,schedule);String stale=targets(schedule);
        switch(mutation){case "pendingAdded" -> apply(login(account(MemberRole.WORKER)),schedule);
            case "selected" -> select(pending,schedule);
            case "individualCancelled" -> {assertThat(cancel(owner,assignment,weather("개별 취소")).statusCode()).isEqualTo(200);}
            case "termsChanged" -> jdbc.update("UPDATE work_schedule SET terms_version=2 WHERE id=?",schedule);
            default -> throw new AssertionError(mutation);}
        var saved=state();String key=key();
        error(all(owner,schedule,key,body(stale,"명단 변경")),409,"WORK_CANCELLATION_TARGETS_CHANGED");assertThat(state()).isEqualTo(saved);
        String fresh=targets(schedule);assertThat(fresh).isNotEqualTo(stale);
        var result=all(owner,schedule,key,body(fresh,"명단 변경"));assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(count("SELECT COUNT(*) FROM work_cancellation_receipt")).isEqualTo(1);
    }

    @Test void samePendingCountWithDifferentPersonChangesTargetsVersion() throws Exception {
        var first=login(account(MemberRole.WORKER));long app=apply(first,schedule);var before=preview(owner,schedule);
        assertThat(first.post("/api/me/applications/"+app+"/withdrawal","application/json","",first.csrf()).statusCode()).isEqualTo(200);
        apply(login(account(MemberRole.WORKER)),schedule);var after=preview(owner,schedule);
        assertThat(number(before,"$.pendingCount")).isEqualTo(number(after,"$.pendingCount"));
        assertThat(JsonPath.<String>read(after.body(),"$.targetsVersion")).isNotEqualTo(JsonPath.<String>read(before.body(),"$.targetsVersion"));
        var saved=state();error(all(owner,schedule,key(),body(JsonPath.read(before.body(),"$.targetsVersion"),"사람 교체")),409,"WORK_CANCELLATION_TARGETS_CHANGED");assertThat(state()).isEqualTo(saved);
    }

    @Test void replayAfterReasonRevisionAndStartReturnsImmutableFirstReceipt() throws Exception {
        String version=targets(schedule),key=key();var first=all(owner,schedule,key,body(version,"  최초 사유  "));success(first,1,0,0);
        String originalVersion=JsonPath.read(first.body(),"$.items[0].sourceVersion");
        now.set(start.plusSeconds(86400));var revised=revise(assignment,"사유 보완");assertThat(revised.statusCode()).as(revised.body()).isEqualTo(200);
        assertThat(JsonPath.<String>read(revised.body(),"$.sourceVersion")).isEqualTo("2");
        var saved=state();var replay=all(owner,schedule,key.toUpperCase(java.util.Locale.ROOT),body(version.toUpperCase(java.util.Locale.ROOT),"최초 사유"));
        assertThat(replay.statusCode()).isEqualTo(200);sameBody(first,replay);assertThat(state()).isEqualTo(saved);
        assertThat(originalVersion).isEqualTo("1");
        var feed=feed(worker.getId(),null,100);assertThat(feed.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(feed.body(),"$.items[*].sourceVersion")).containsExactly("1","2");
        assertThat(JsonPath.<List<String>>read(feed.body(),"$.items[*].reasonDetail")).containsExactly("최초 사유","사유 보완");
        assertThat(jdbc.queryForList("SELECT sequence_no FROM work_change_version ORDER BY sequence_no",Long.class)).containsExactly(1L,2L);
    }

    @Test void revisingExistingCancellationDoesNotInvalidateRosterOrRewriteIt() throws Exception {
        assertThat(cancel(owner,assignment,weather("기존 취소")).statusCode()).isEqualTo(200);String version=targets(schedule);
        assertThat(revise(assignment,"기존 취소 보완").statusCode()).isEqualTo(200);assertThat(targets(schedule)).isEqualTo(version);
        var old=jdbc.queryForList("SELECT * FROM work_change");var history=jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id");
        success(all(owner,schedule,key(),body(version,"새 전체 사유")),0,1,0);
        assertThat(jdbc.queryForList("SELECT * FROM work_change")).isEqualTo(old);
        assertThat(jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id")).isEqualTo(history);
    }

    @ParameterizedTest @ValueSource(strings={"detail","reason","version","schedule"})
    void successfulKeyWithDifferentFingerprintIsConflict(String changed) throws Exception {
        String version=targets(schedule),key=key();success(all(owner,schedule,key,body(version,"원본")),1,0,0);
        long target=changed.equals("schedule")?createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31)):schedule;
        String request=switch(changed){case "detail" -> body(version,"다름");case "reason" -> json(Map.of("expectedTargetsVersion",version,"reasonCode","OTHER","reasonDetail","원본"));
            case "version" -> body(targets(schedule),"원본");case "schedule" -> body(targets(target),"원본");default -> throw new AssertionError(changed);};
        var saved=state();error(all(owner,target,key,request),409,"IDEMPOTENCY_KEY_CONFLICT");assertThat(state()).isEqualTo(saved);
    }

    @Test void newKeyAfterSuccessDoesNotDuplicateChangesOrPendingNotifications() throws Exception {
        apply(login(account(MemberRole.WORKER)),schedule);
        success(all(owner,schedule,key(),body(targets(schedule),"첫 취소")),1,0,1);
        var events=List.of(jdbc.queryForList("SELECT * FROM work_change"),jdbc.queryForList("SELECT * FROM work_change_version"),jdbc.queryForList("SELECT * FROM farm_notification"));
        success(all(owner,schedule,key(),body(targets(schedule),"다른 키")),0,1,0);
        assertThat(List.of(jdbc.queryForList("SELECT * FROM work_change"),jdbc.queryForList("SELECT * FROM work_change_version"),jdbc.queryForList("SELECT * FROM farm_notification"))).isEqualTo(events);
        assertThat(count("SELECT COUNT(*) FROM work_cancellation_receipt")).isEqualTo(2);
    }

    @ParameterizedTest @ValueSource(strings={"EARLY_ENDED","COMPLETED"})
    void finishedAssignmentRejectsWholeRosterWithoutPartialCancellation(String state) throws Exception {
        long second=applyAndSelect(login(account(MemberRole.WORKER)),schedule)[1];apply(login(account(MemberRole.WORKER)),schedule);
        if(state.equals("EARLY_ENDED")){now.set(start.plusSeconds(7200));var ended=owner.post("/api/work-assignments/"+second+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","OTHER")),owner.csrf());assertThat(ended.statusCode()).as(ended.body()).isEqualTo(200);}
        else {now.set(start.plusSeconds(9*3600));var completed=owner.post("/api/work-assignments/"+second+"/completion","application/json","",owner.csrf());assertThat(completed.statusCode()).as(completed.body()).isEqualTo(200);}
        // 서버 상태 검증이 시간 검증보다 먼저 적용되는지 확인한다. 실제 시간 경과를 모사하지 않는다.
        String version=targets(schedule);var saved=state();
        error(all(owner,schedule,key(),body(version,"전체 거절")),409,"WORK_ALREADY_FINISHED");assertThat(state()).isEqualTo(saved);
        assertThat(count("SELECT COUNT(*) FROM work_change WHERE assignment_id=?",assignment)).isZero();
    }

    @ParameterizedTest @ValueSource(strings={"before","at","after"})
    void assignmentStartBoundaryIsStrictBeforeAndAllOrNothing(String boundary) throws Exception {
        apply(login(account(MemberRole.WORKER)),schedule);String version=targets(schedule);
        now.set(boundary.equals("before")?start.minusNanos(1):boundary.equals("at")?start:start.plusNanos(1));var saved=state();
        var result=all(owner,schedule,key(),body(version,"시각 경계"));
        if(boundary.equals("before"))success(result,1,0,1);
        else {error(result,409,"WORK_ALREADY_STARTED");assertThat(state()).isEqualTo(saved);}
    }

    @ParameterizedTest @ValueSource(strings={"missingKey","invalidKey","invalidVersion","missingWeather","unexpectedWeather","tooLong","numeric"})
    void invalidInputDoesNotReserveKeyOrMutateRoster(String invalid) throws Exception {
        String key=key();var data=new java.util.LinkedHashMap<String,Object>();data.put("expectedTargetsVersion",targets(schedule));data.put("reasonCode","OTHER");
        switch(invalid){case "missingKey" -> key=null;case "invalidKey" -> key="not-a-v4-key";case "invalidVersion" -> data.put("expectedTargetsVersion","abc");
            case "missingWeather" -> data.put("reasonCode","WEATHER");case "unexpectedWeather" -> data.put("weatherReasonCode","RAIN");case "tooLong" -> data.put("reasonDetail","가".repeat(501));case "numeric" -> data.put("reasonCode",1);default -> throw new AssertionError(invalid);}
        var saved=state();error(all(owner,schedule,key,json(data)),400,"INVALID_REQUEST");assertThat(state()).isEqualTo(saved);
    }

    @Test void csrfRoleAndOtherEmployerCannotReadOrCancelOwnedRoster() throws Exception {
        String body=body(targets(schedule),"권한");var saved=state();
        assertThat(owner.post(allPath(schedule),"application/json",body,null,Map.of("Idempotency-Key",key())).statusCode()).isEqualTo(403);
        var other=login(account(MemberRole.EMPLOYER));error(preview(other,schedule),404,"WORK_SCHEDULE_NOT_FOUND");error(all(other,schedule,key(),body),404,"JOB_POSTING_NOT_FOUND");
        var employee=login(worker);assertThat(preview(employee,schedule).statusCode()).isEqualTo(403);assertThat(all(employee,schedule,key(),body).statusCode()).isEqualTo(403);
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);assertThat(preview(anonymous,schedule).statusCode()).isEqualTo(401);assertThat(all(anonymous,schedule,key(),body).statusCode()).isEqualTo(401);
        assertThat(state()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"versions","receipt"})
    void lateStorageFailureRollsBackEntireBatchAndSameKeyCanRetry(String failure) throws Exception {
        var mix=mixed();String version=targets(schedule),key=key(),body=body(version,"롤백");var saved=state();var reached=new AtomicBoolean();
        if(failure.equals("versions"))doThrow(new DataIntegrityViolationException("test-only insurance batch failure")).when(versions).saveAllAndFlush(org.mockito.ArgumentMatchers.any());
        else doAnswer(invocation->{
            // 실제 HTTP 트랜잭션의 JDBC로 모든 업무 쓰기와 보험 배치 flush 도달을 확인한다.
            assertThat(count("SELECT COUNT(*) FROM work_change")).isEqualTo(3);
            assertThat(count("SELECT COUNT(*) FROM work_change_version")).isEqualTo(3);
            assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE id=? AND status='CLOSED'",schedule)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='NOT_SELECTED' AND not_selected_reason_code='WORK_CANCELLED'",mix.pending())).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED' AND work_schedule_id=?",schedule)).isEqualTo(4);
            assertThat(count("SELECT COUNT(*) FROM insurance_change_stream WHERE last_sequence=1")).isEqualTo(3);
            reached.set(true);throw new DataAccessResourceFailureException("test-only receipt storage failure");
        }).when(receipts).saveAndFlush(org.mockito.ArgumentMatchers.any());
        error(all(owner,schedule,key,body),failure.equals("versions")?409:503,failure.equals("versions")?"WORK_STATE_CONFLICT":"SERVICE_UNAVAILABLE");
        if(failure.equals("receipt"))assertThat(reached).isTrue();assertThat(state()).isEqualTo(saved);
        // 주입한 오류만 제거하고 같은 요청 키가 실패 결과에 예약되지 않았는지 확인한다.
        org.mockito.Mockito.reset(versions,receipts);
        success(all(owner,schedule,key,body),2,1,1);assertThat(count("SELECT COUNT(*) FROM work_cancellation_receipt")).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"same","different"}) @Timeout(45)
    void concurrentSameKeyHasOneReceiptAndNoDuplicateSideEffects(String mode) throws Exception {
        String version=targets(schedule),key=key();var other=login(employer);var csrf1=owner.csrf();var csrf2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.post(allPath(schedule),"application/json",body(version,"A"),csrf1,Map.of("Idempotency-Key",key));});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.post(allPath(schedule),"application/json",body(version,mode.equals("same")?"A":"B"),csrf2,Map.of("Idempotency-Key",key));});
            try {assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var ra=a.get(20,TimeUnit.SECONDS);var rb=b.get(20,TimeUnit.SECONDS);
                if(mode.equals("same")){assertThat(ra.statusCode()).as(ra.body()).isEqualTo(200);assertThat(rb.statusCode()).as(rb.body()).isEqualTo(200);sameBody(ra,rb);}
                else {assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(200,409);error(ra.statusCode()==409?ra:rb,409,"IDEMPOTENCY_KEY_CONFLICT");}
                assertThat(count("SELECT COUNT(*) FROM work_cancellation_receipt")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM work_change")).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM work_change_version")).isEqualTo(1);assertThat(count("SELECT last_sequence FROM insurance_change_stream WHERE worker_id=?",worker.getId())).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='WORK_CANCELLED'")).isEqualTo(1);
            } finally {gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @Test void exhaustedWorkerSequenceRejectsWholeBatchAndPreservesExistingEvent() throws Exception {
        assertThat(cancel(owner,assignment,weather("이전 이벤트")).statusCode()).isEqualTo(200);
        long other=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));applyAndSelect(login(worker),other);
        jdbc.update("UPDATE insurance_change_stream SET last_sequence=? WHERE worker_id=?",Long.MAX_VALUE,worker.getId());
        String version=targets(other);var saved=state();error(all(owner,other,key(),body(version,"순번 한도")),409,"WORK_CHANGE_SEQUENCE_EXHAUSTED");assertThat(state()).isEqualTo(saved);
    }

    @Test void mysqlEnforcesUniqueEmployerRequestKey() throws Exception {
        success(all(owner,schedule,key(),body(targets(schedule),"키 제약")),1,0,0);var saved=state();
        String columns="employer_id,request_key,job_posting_id,work_schedule_id,request_fingerprint,response_payload,created_at_utc";
        assertThatThrownBy(()->jdbc.update("INSERT INTO work_cancellation_receipt ("+columns+") SELECT "+columns+" FROM work_cancellation_receipt"))
            .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_work_cancel_receipt_employer_key");assertThat(state()).isEqualTo(saved);
    }

    private record Mixed(long secondAssignment,long cancelledAssignment,long pending,long withdrawn,long historical){}
    private Mixed mixed()throws Exception {
        long second=applyAndSelect(login(account(MemberRole.WORKER)),schedule)[1];long cancelled=applyAndSelect(login(account(MemberRole.WORKER)),schedule)[1];
        assertThat(cancel(owner,cancelled,weather("기존 개인 취소")).statusCode()).isEqualTo(200);
        long pending=apply(login(account(MemberRole.WORKER)),schedule);
        var withdrawnClient=login(account(MemberRole.WORKER));long withdrawn=apply(withdrawnClient,schedule);withdraw(withdrawnClient,withdrawn);
        var historicalClient=login(account(MemberRole.WORKER));long historical=apply(historicalClient,schedule);withdraw(historicalClient,historical);long current=apply(historicalClient,schedule);withdraw(historicalClient,current);
        // 현재 철회 2명 중 한 명은 명단에서 제외하지 않고 그대로 두므로 총 현재 명단은 6명이다.
        return new Mixed(second,cancelled,pending,withdrawn,historical);
    }
    private void withdraw(FarmAuthClient client,long app)throws Exception{var result=client.post("/api/me/applications/"+app+"/withdrawal","application/json","",client.csrf());assertThat(result.statusCode()).as(result.body()).isEqualTo(200);}
    private String allPath(long s){return "/api/job-postings/"+posting+"/schedules/"+s+"/work-cancellations";}
    private HttpResponse<String> preview(FarmAuthClient client,long s)throws Exception{return client.get(allPath(s)+"/preview");}
    private String targets(long s)throws Exception{var response=preview(owner,s);assertThat(response.statusCode()).as(response.body()).isEqualTo(200);return JsonPath.read(response.body(),"$.targetsVersion");}
    private static String key(){return UUID.randomUUID().toString();}
    private static String body(String version,String detail){return json(Map.of("expectedTargetsVersion",version,"reasonCode","WEATHER","weatherReasonCode","WIND","reasonDetail",detail));}
    private HttpResponse<String> all(FarmAuthClient client,long s,String key,String body)throws Exception{return client.post(allPath(s),"application/json",body,client.csrf(),key==null?Map.of():Map.of("Idempotency-Key",key));}
    private HttpResponse<String> revise(long id,String detail)throws Exception{return owner.put("/api/work-assignments/"+id+"/change/reason","application/json",json(Map.of("expectedSourceVersion","1","reasonCode","OTHER","reasonDetail",detail)),owner.csrf());}
    private static void success(HttpResponse<String> response,long cancelled,long existing,long pending){assertThat(response.statusCode()).as(response.body()).isEqualTo(200);assertThat(JsonPath.<String>read(response.body(),"$.recruitmentStatus")).isEqualTo("CLOSED");assertThat(number(response,"$.newlyCancelledCount")).isEqualTo(cancelled);assertThat(number(response,"$.alreadyCancelledCount")).isEqualTo(existing);assertThat(number(response,"$.notSelectedCount")).isEqualTo(pending);assertThat(JsonPath.<List<Object>>read(response.body(),"$.items")).hasSize((int)cancelled);}
    private List<Object> state(){var state=new ArrayList<Object>();for(String table:List.of("job_posting","work_schedule","application","work_assignment","work_change","work_change_version","insurance_change_stream","farm_notification","work_cancellation_receipt","work_cancellation_request_lock"))state.add(jdbc.queryForList("SELECT * FROM "+table+" ORDER BY "+(table.equals("insurance_change_stream")?"worker_id":table.equals("work_cancellation_request_lock")?"employer_id":"id")));return state;}
    private Member account(MemberRole role){return members.saveAndFlush(new Member("cancel-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"취소 통합 계정",role));}
    private FarmAuthClient login(Member member)throws Exception{
        var client=new FarmAuthClient(port);clients.add(client);assertThat(client.login(member.getLoginId(),PASSWORD,client.csrf()).statusCode()).isEqualTo(204);return client;
    }
    private long createSchedule(LocalDate date){return insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,status,terms_version) VALUES (?,?,?,?,'OPEN',1)",posting,date,date.atTime(8,0),date.atTime(17,0));}
    private long apply(FarmAuthClient client,long s)throws Exception {
        var response=client.post("/api/job-postings/"+posting+"/applications","application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),client.csrf(),Map.of("Idempotency-Key",UUID.randomUUID().toString()));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);return number(response,"$.applications[0].applicationId");
    }
    private long select(long app,long s)throws Exception {
        var response=owner.post("/api/job-postings/"+posting+"/schedules/"+s+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",1)),owner.csrf());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);return number(response,"$.assignmentId");
    }
    private long[] applyAndSelect(FarmAuthClient client,long s)throws Exception{long app=apply(client,s);return new long[]{app,select(app,s)};}
    private long insert(String sql,Object...args){var keys=new GeneratedKeyHolder();jdbc.update(connection->{var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);return statement;},keys);return java.util.Objects.requireNonNull(keys.getKey()).longValue();}
    private static String cancellation(long id){return "/api/work-assignments/"+id+"/cancellation";}
    private static String weather(String detail){return json(Map.of("reasonCode","WEATHER","weatherReasonCode","WIND","reasonDetail",detail));}
    private HttpResponse<String> cancel(FarmAuthClient c,long id,String body)throws Exception{return c.post(cancellation(id),"application/json",body,c.csrf());}
    private static String feedPath(long worker,String cursor,int limit){return "/api/internal/insurance/workers/"+worker+"/work-changes?limit="+limit+(cursor==null?"":"&cursor="+cursor);}
    private HttpResponse<String> feed(long id,String cursor,int limit)throws Exception{
        var service=new FarmAuthClient(port);clients.add(service);return service.get(feedPath(id,cursor,limit),"Authorization","Bearer "+TOKEN);
    }
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    private static void sameBody(HttpResponse<String> a,HttpResponse<String> b){assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));}
    private static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(JsonPath.<String>read(r.body(),"$.code")).isEqualTo(code);}
}
