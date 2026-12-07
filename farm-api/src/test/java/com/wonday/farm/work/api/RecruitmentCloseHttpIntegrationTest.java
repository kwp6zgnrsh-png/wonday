package com.wonday.farm.work.api;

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
import com.wonday.farm.work.repository.RecruitmentClosureRepository;
import com.wonday.farm.work.repository.RecruitmentCloseReceiptRepository;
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

// 실제 HTTP·Security·전용 MySQL에서 일반 모집 마감과 날짜 전체 취소의 차이를 검증한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+RecruitmentCloseHttpIntegrationTest.TOKEN)
class RecruitmentCloseHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="recruitment-close-integration-only-token";
    private static final String PASSWORD="recruitment-close-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager entities;
    @MockitoBean(name="jobClock") Clock jobClock;
    @MockitoBean(name="insuranceChangeClock") Clock changeClock;
    @MockitoBean(name="workCompletionClock") Clock completionClock;
    @MockitoBean(name="farmWonbankClock") Clock wonbankClock;
    @MockitoSpyBean RecruitmentClosureRepository closures;
    @MockitoSpyBean RecruitmentCloseReceiptRepository receipts;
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
        when(jobClock.instant()).thenAnswer(invocation -> now.get());
        when(jobClock.getZone()).thenReturn(ZoneOffset.UTC);
        posting=insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,default_headcount,"
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'모집 마감 통합 공고','마감 이력 검증',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',10,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        assignment=applyAndSelect(login(worker),schedule)[1];
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}



    @Test void previewCountsOnlyCurrentRoundsAndDoesNotWrite() throws Exception {
        var mix=mixed();var saved=state();var result=preview(owner,schedule);
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(number(result,"$.confirmedCount")).isEqualTo(3);assertThat(number(result,"$.pendingCount")).isEqualTo(1);
        assertThat(JsonPath.<List<Object>>read(result.body(),"$.items")).hasSize(7);
        assertThat(JsonPath.<List<String>>read(result.body(),"$.items[*].workStatus")).containsExactlyInAnyOrder("CONFIRMED","CANCELLED","EARLY_ENDED","COMPLETED","PENDING","NOT_SELECTED","NOT_SELECTED");
        assertThat(JsonPath.<List<Number>>read(result.body(),"$.items[*].applicationId").stream().map(Number::longValue).toList()).doesNotContain(mix.historical());
        assertThat(JsonPath.<String>read(result.body(),"$.targetsVersion")).matches("[0-9a-f]{64}");
        sameBody(result,preview(owner,schedule));assertThat(state()).isEqualTo(saved);
    }

    @Test void mixedRosterClosesPendingOnlyAndPreservesAllWorkAndInsuranceHistory() throws Exception {
        var mix=mixed();var preserved=workHistory();
        var oldApps=jdbc.queryForList("SELECT * FROM application WHERE work_schedule_id=? AND id<>? ORDER BY id",schedule,mix.pending());
        long other=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));long otherApp=apply(login(account(MemberRole.WORKER)),other);
        var otherSchedule=jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",other);var otherApplication=jdbc.queryForList("SELECT * FROM application WHERE id=?",otherApp);
        String version=targets(schedule),key=key();now.set(now.get().plusNanos(123456789));var expected=LocalDateTime.ofInstant(now.get(),ZoneOffset.UTC).withNano(123456000);
        var result=close(owner,schedule,key,body(version));success(result,3,1);long id=number(result,"$.closureId");
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(java.time.OffsetDateTime.parse(JsonPath.read(result.body(),"$.closedAt")).getOffset()).isEqualTo(ZoneOffset.ofHours(9));
        LocalDateTime stored=jdbc.queryForObject("SELECT closed_at_utc FROM recruitment_closure WHERE id=?",LocalDateTime.class,id);assertThat(stored).isEqualTo(expected);
        assertThat(count("SELECT COUNT(*) FROM recruitment_closure WHERE id=? AND employer_id=? AND job_posting_id=? AND work_schedule_id=? AND previous_status='OPEN' AND confirmed_count=3 AND not_selected_count=1",id,employer.getId(),posting,schedule)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='NOT_SELECTED' AND not_selected_reason_code='RECRUITMENT_CLOSED' AND recruitment_closure_id=? AND is_current=1",mix.pending(),id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE id=? AND status='CLOSED' AND recruitment_closure_id=? AND terms_version=1",schedule,id)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT * FROM application WHERE work_schedule_id=? AND id<>? ORDER BY id",schedule,mix.pending())).isEqualTo(oldApps);
        assertThat(workHistory()).isEqualTo(preserved);
        assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='NOT_SELECTED' AND application_id=? AND event_key=? AND recipient_role='WORKER'",mix.pending(),"closed:"+id+":"+mix.pending())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM recruitment_close_receipt WHERE employer_id=? AND request_key=? AND closure_id=?",employer.getId(),key,id)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT * FROM work_schedule WHERE id=?",other)).isEqualTo(otherSchedule);
        assertThat(jdbc.queryForList("SELECT * FROM application WHERE id=?",otherApp)).isEqualTo(otherApplication);
    }

    @ParameterizedTest @ValueSource(strings={"OPEN","PAUSED"})
    void supportedActiveStateCreatesMatchingClosure(String status) throws Exception {
        jdbc.update("UPDATE work_schedule SET status=? WHERE id=?",status,schedule);
        var result=close(owner,schedule,key(),body(targets(schedule)));success(result,1,0);
        assertThat(jdbc.queryForObject("SELECT previous_status FROM recruitment_closure",String.class)).isEqualTo(status);
        assertThat(count("SELECT recruitment_closure_id FROM work_schedule WHERE id=?",schedule)).isEqualTo(number(result,"$.closureId"));
    }

    @ParameterizedTest @ValueSource(strings={"before","at","after"})
    void closingIsAllowedRegardlessOfStartAndEndTime(String moment) throws Exception {
        apply(login(account(MemberRole.WORKER)),schedule);String version=targets(schedule);
        now.set(moment.equals("before")?start.minusNanos(1):moment.equals("at")?start:start.plusSeconds(10*86400));
        var history=workHistory();success(close(owner,schedule,key(),body(version)),1,1);assertThat(workHistory()).isEqualTo(history);
    }

    @Test void emptyScheduleCreatesZeroCountClosureWithoutWorkOrInsuranceWrites() throws Exception {
        long target=createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31));var history=workHistory();
        var result=close(owner,target,key(),body(targets(target)));success(result,0,0);assertThat(number(result,"$.closureId")).isPositive();assertThat(workHistory()).isEqualTo(history);
    }

    @Test void newKeyForAlreadyClosedScheduleReusesClosureWithoutDuplicateRejections() throws Exception {
        long app=apply(login(account(MemberRole.WORKER)),schedule);
        var first=close(owner,schedule,key(),body(targets(schedule)));success(first,1,1);
        var oldClosures=jdbc.queryForList("SELECT * FROM recruitment_closure");var oldApps=jdbc.queryForList("SELECT * FROM application ORDER BY id");var oldNotifications=jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id");
        var next=close(owner,schedule,key(),body(targets(schedule)));success(next,1,0);
        assertThat(number(next,"$.closureId")).isEqualTo(number(first,"$.closureId"));assertThat(JsonPath.<String>read(next.body(),"$.closedAt")).isEqualTo(JsonPath.<String>read(first.body(),"$.closedAt"));
        assertThat(jdbc.queryForList("SELECT * FROM recruitment_closure")).isEqualTo(oldClosures);assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(oldApps);assertThat(jdbc.queryForList("SELECT * FROM farm_notification ORDER BY id")).isEqualTo(oldNotifications);
        assertThat(count("SELECT COUNT(*) FROM recruitment_close_receipt")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND recruitment_closure_id=?",app,number(first,"$.closureId"))).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"legacy","allCancelled"})
    void closedWithoutGeneralClosureDoesNotInventHistory(String origin) throws Exception {
        if(origin.equals("legacy"))jdbc.update("UPDATE work_schedule SET status='CLOSED' WHERE id=?",schedule);
        else {var preview=owner.get(allPath(schedule)+"/preview");assertThat(preview.statusCode()).isEqualTo(200);String version=JsonPath.read(preview.body(),"$.targetsVersion");var cancelled=owner.post(allPath(schedule),"application/json",json(Map.of("expectedTargetsVersion",version,"reasonCode","OTHER")),owner.csrf(),Map.of("Idempotency-Key",key()));assertThat(cancelled.statusCode()).as(cancelled.body()).isEqualTo(200);}
        var before=workHistory();var result=close(owner,schedule,key(),body(targets(schedule)));success(result,origin.equals("legacy")?1:0,0);
        assertThat(JsonPath.<Object>read(result.body(),"$.closureId")).isNull();assertThat(JsonPath.<Object>read(result.body(),"$.closedAt")).isNull();
        assertThat(count("SELECT COUNT(*) FROM recruitment_closure")).isZero();assertThat(workHistory()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings={"pending","selection","withdrawal","terms","capacity"})
    void staleTargetsRejectWithoutReservingKeyAndFreshRetrySucceeds(String mutation) throws Exception {
        var person=login(account(MemberRole.WORKER));long app=apply(person,schedule);String old=targets(schedule);
        switch(mutation){case "pending" -> apply(login(account(MemberRole.WORKER)),schedule);case "selection" -> select(app,schedule);case "withdrawal" -> withdraw(person,app);
            case "terms" -> jdbc.update("UPDATE work_schedule SET terms_version=2 WHERE id=?",schedule);case "capacity" -> jdbc.update("UPDATE job_posting SET default_headcount=11 WHERE id=?",posting);default -> throw new AssertionError(mutation);}
        var saved=state();String key=key();error(close(owner,schedule,key,body(old)),409,"TARGETS_CHANGED");assertThat(state()).isEqualTo(saved);
        String fresh=targets(schedule);assertThat(fresh).isNotEqualTo(old);assertThat(close(owner,schedule,key,body(fresh)).statusCode()).isEqualTo(200);
        assertThat(count("SELECT COUNT(*) FROM recruitment_close_receipt")).isEqualTo(1);
    }

    @Test void replacingPendingPersonAtSameCountInvalidatesPreview() throws Exception {
        var person=login(account(MemberRole.WORKER));long app=apply(person,schedule);var first=preview(owner,schedule);withdraw(person,app);apply(login(account(MemberRole.WORKER)),schedule);var second=preview(owner,schedule);
        assertThat(number(first,"$.pendingCount")).isEqualTo(number(second,"$.pendingCount"));
        assertThat(JsonPath.<String>read(first.body(),"$.targetsVersion")).isNotEqualTo(JsonPath.<String>read(second.body(),"$.targetsVersion"));
        var saved=state();error(close(owner,schedule,key(),body(JsonPath.read(first.body(),"$.targetsVersion"))),409,"TARGETS_CHANGED");assertThat(state()).isEqualTo(saved);
    }

    @Test void reasonRevisionOfAlreadyCancelledAssignmentDoesNotInvalidateRoster() throws Exception {
        assertThat(cancel(owner,assignment,weather("개별 취소")).statusCode()).isEqualTo(200);String version=targets(schedule);
        var revised=owner.put("/api/work-assignments/"+assignment+"/change/reason","application/json",json(Map.of("expectedSourceVersion","1","reasonCode","OTHER","reasonDetail","보완")),owner.csrf());assertThat(revised.statusCode()).isEqualTo(200);
        assertThat(targets(schedule)).isEqualTo(version);var history=workHistory();success(close(owner,schedule,key(),body(version)),0,0);assertThat(workHistory()).isEqualTo(history);
    }

    @ParameterizedTest @ValueSource(strings={"OPEN","REMOVED"})
    void oldKeyReplaysOriginalWithoutChangingNewerScheduleState(String changed) throws Exception {
        apply(login(account(MemberRole.WORKER)),schedule);String version=targets(schedule),key=key();var first=close(owner,schedule,key,body(version));success(first,1,1);
        // 재개 API 검증과 구분: 이후 상태만 JDBC fixture로 만든다.
        jdbc.update("UPDATE work_schedule SET status=?,recruitment_closure_id=NULL WHERE id=?",changed,schedule);
        var saved=state();now.set(start.plusSeconds(86400));var replay=close(owner,schedule,key.toUpperCase(java.util.Locale.ROOT),body(version.toUpperCase(java.util.Locale.ROOT)));
        assertThat(replay.statusCode()).isEqualTo(200);sameBody(first,replay);assertThat(state()).isEqualTo(saved);
    }

    @Test void originalKeyStillReplaysOldClosureAfterReopenAndSecondClosure() throws Exception {
        String version=targets(schedule),key=key();var first=close(owner,schedule,key,body(version));success(first,1,0);
        jdbc.update("UPDATE work_schedule SET status='OPEN',recruitment_closure_id=NULL WHERE id=?",schedule);
        long app=apply(login(account(MemberRole.WORKER)),schedule);now.set(now.get().plusSeconds(60));
        var second=close(owner,schedule,key(),body(targets(schedule)));success(second,1,1);assertThat(number(second,"$.closureId")).isNotEqualTo(number(first,"$.closureId"));
        var saved=state();var replay=close(owner,schedule,key,body(version));assertThat(replay.statusCode()).isEqualTo(200);sameBody(first,replay);assertThat(state()).isEqualTo(saved);
        assertThat(count("SELECT recruitment_closure_id FROM application WHERE id=?",app)).isEqualTo(number(second,"$.closureId"));
        assertThat(count("SELECT COUNT(*) FROM recruitment_closure")).isEqualTo(2);
    }

    @ParameterizedTest @ValueSource(strings={"version","schedule"})
    void successfulKeyWithDifferentFingerprintIsConflict(String changed) throws Exception {
        String version=targets(schedule),key=key();success(close(owner,schedule,key,body(version)),1,0);
        long target=changed.equals("schedule")?createSchedule(LocalDate.now(ZoneOffset.UTC).plusDays(31)):schedule;
        var saved=state();error(close(owner,target,key,body(targets(target))),409,"IDEMPOTENCY_KEY_CONFLICT");assertThat(state()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missingKey","invalidKey","missingVersion","shortVersion","numericVersion","nonHex"})
    void malformedInputCannotReserveKeyOrChangeRoster(String invalid) throws Exception {
        String key=key();var request=new java.util.LinkedHashMap<String,Object>();request.put("expectedTargetsVersion",targets(schedule));
        switch(invalid){case "missingKey" -> key=null;case "invalidKey" -> key="wrong";case "missingVersion" -> request.clear();case "shortVersion" -> request.put("expectedTargetsVersion","abc");case "numericVersion" -> request.put("expectedTargetsVersion",1);case "nonHex" -> request.put("expectedTargetsVersion","g".repeat(64));default -> throw new AssertionError(invalid);}
        var saved=state();error(close(owner,schedule,key,json(request)),400,"INVALID_REQUEST");assertThat(state()).isEqualTo(saved);
    }

    @Test void removedScheduleRejectsNewClosureWithoutMutation() throws Exception {
        jdbc.update("UPDATE work_schedule SET status='REMOVED' WHERE id=?",schedule);String version=targets(schedule);var saved=state();error(close(owner,schedule,key(),body(version)),409,"RECRUITMENT_CANCELLED");assertThat(state()).isEqualTo(saved);
    }

    @Test void csrfRoleAndOwnershipProtectBothPreviewAndClose() throws Exception {
        String body=body(targets(schedule));var saved=state();
        assertThat(owner.post(closePath(schedule),"application/json",body,null,Map.of("Idempotency-Key",key())).statusCode()).isEqualTo(403);
        var other=login(account(MemberRole.EMPLOYER));error(preview(other,schedule),404,"WORK_SCHEDULE_NOT_FOUND");error(close(other,schedule,key(),body),404,"JOB_POSTING_NOT_FOUND");
        var person=login(worker);assertThat(preview(person,schedule).statusCode()).isEqualTo(403);assertThat(close(person,schedule,key(),body).statusCode()).isEqualTo(403);
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);assertThat(preview(anonymous,schedule).statusCode()).isEqualTo(401);assertThat(close(anonymous,schedule,key(),body).statusCode()).isEqualTo(401);assertThat(state()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"closure","receipt"})
    void lateFailureRollsBackClosureApplicationsScheduleNotificationsAndKey(String failure) throws Exception {
        long app=apply(login(account(MemberRole.WORKER)),schedule);String version=targets(schedule),key=key(),request=body(version);var saved=state();var reached=new AtomicBoolean();
        if(failure.equals("closure"))doThrow(new DataIntegrityViolationException("test-only closure insert failure")).when(closures).saveAndFlush(org.mockito.ArgumentMatchers.any());
        else doAnswer(invocation->{
            // 마지막 영수증 저장을 가로채므로 아직 dirty인 일정까지 실제 DB에 flush한 뒤 실패시킨다.
            entities.flush();
            assertThat(count("SELECT COUNT(*) FROM recruitment_closure")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE id=? AND status='CLOSED' AND recruitment_closure_id IS NOT NULL",schedule)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM application WHERE id=? AND status='NOT_SELECTED' AND not_selected_reason_code='RECRUITMENT_CLOSED' AND recruitment_closure_id IS NOT NULL",app)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='NOT_SELECTED' AND application_id=?",app)).isEqualTo(1);
            reached.set(true);throw new DataAccessResourceFailureException("test-only receipt insert failure");
        }).when(receipts).saveAndFlush(org.mockito.ArgumentMatchers.any());
        error(close(owner,schedule,key,request),failure.equals("closure")?409:503,failure.equals("closure")?"WORK_STATE_CONFLICT":"SERVICE_UNAVAILABLE");
        if(failure.equals("receipt"))assertThat(reached).isTrue();assertThat(state()).isEqualTo(saved);
        org.mockito.Mockito.reset(closures,receipts);success(close(owner,schedule,key,request),1,1);assertThat(count("SELECT COUNT(*) FROM recruitment_close_receipt")).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"selectionFirst","closeFirst"})
    void sequentialOrdersDefineValidSelectionAndCloseOutcomes(String order) throws Exception {
        long app=apply(login(account(MemberRole.WORKER)),schedule);String version=targets(schedule);
        if(order.equals("selectionFirst")){
            select(app,schedule);error(close(owner,schedule,key(),body(version)),409,"TARGETS_CHANGED");
            success(close(owner,schedule,key(),body(targets(schedule))),2,0);
        }else{
            success(close(owner,schedule,key(),body(version)),1,1);error(selection(owner,app,owner.csrf()),409,"APPLICATION_NOT_PENDING");
            assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=?",app)).isZero();
        }
    }

    @Test @Timeout(45) void concurrentSelectionAndCloseNeverLoseConfirmedWorkOrCloseWithStaleCount() throws Exception {
        long app=apply(login(account(MemberRole.WORKER)),schedule);
        jdbc.update("UPDATE job_posting SET default_headcount=2 WHERE id=?",posting);
        String version=targets(schedule),key=key();var selector=login(employer);var closeCsrf=owner.csrf();var selectCsrf=selector.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.post(closePath(schedule),"application/json",body(version),closeCsrf,Map.of("Idempotency-Key",key));});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return selection(selector,app,selectCsrf);});
            try {assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var closed=a.get(20,TimeUnit.SECONDS);var selected=b.get(20,TimeUnit.SECONDS);
                if(selected.statusCode()==201){error(closed,409,"TARGETS_CHANGED");assertThat(count("SELECT COUNT(*) FROM work_assignment")).isEqualTo(2);assertThat(count("SELECT COUNT(*) FROM recruitment_closure")).isZero();assertThat(count("SELECT COUNT(*) FROM recruitment_close_receipt")).isZero();assertThat(jdbc.queryForObject("SELECT status FROM work_schedule WHERE id=?",String.class,schedule)).isEqualTo("OPEN");}
                else {success(closed,1,1);error(selected,409,"APPLICATION_NOT_PENDING");assertThat(count("SELECT COUNT(*) FROM work_assignment")).isEqualTo(1);assertThat(count("SELECT confirmed_count FROM recruitment_closure")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='NOT_SELECTED' AND application_id=?",app)).isEqualTo(1);}
                assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE id=?",assignment)).isEqualTo(1);
            }finally {gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @Test @Timeout(45) void concurrentSameKeyReplaysOneClosureAndOnePendingNotification() throws Exception {
        long app=apply(login(account(MemberRole.WORKER)),schedule);String version=targets(schedule),key=key();var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.post(closePath(schedule),"application/json",body(version),c1,Map.of("Idempotency-Key",key));});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.post(closePath(schedule),"application/json",body(version),c2,Map.of("Idempotency-Key",key));});
            try {assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var first=a.get(20,TimeUnit.SECONDS);var second=b.get(20,TimeUnit.SECONDS);success(first,1,1);success(second,1,1);sameBody(first,second);
                assertThat(count("SELECT COUNT(*) FROM recruitment_closure")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM recruitment_close_receipt")).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='NOT_SELECTED' AND application_id=?",app)).isEqualTo(1);
            }finally {gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @Test void mysqlRejectsDuplicateEmployerRequestKey() throws Exception {
        success(close(owner,schedule,key(),body(targets(schedule))),1,0);var saved=state();
        String columns="employer_id,request_key,job_posting_id,work_schedule_id,closure_id,request_fingerprint,response_payload,created_at_utc";
        assertThatThrownBy(()->jdbc.update("INSERT INTO recruitment_close_receipt ("+columns+") SELECT "+columns+" FROM recruitment_close_receipt")).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_recruitment_close_employer_key");assertThat(state()).isEqualTo(saved);
    }

    private record Mixed(long pending,long historical){}
    private Mixed mixed()throws Exception {
        long cancelled=applyAndSelect(login(account(MemberRole.WORKER)),schedule)[1];long early=applyAndSelect(login(account(MemberRole.WORKER)),schedule)[1];long completed=applyAndSelect(login(account(MemberRole.WORKER)),schedule)[1];
        long pending=apply(login(account(MemberRole.WORKER)),schedule);var withdrawn=login(account(MemberRole.WORKER));withdraw(withdrawn,apply(withdrawn,schedule));
        var historicalClient=login(account(MemberRole.WORKER));long historical=apply(historicalClient,schedule);withdraw(historicalClient,historical);long current=apply(historicalClient,schedule);withdraw(historicalClient,current);
        assertThat(cancel(owner,cancelled,weather("기존 취소")).statusCode()).isEqualTo(200);
        now.set(start.plusSeconds(7200));var ended=owner.post("/api/work-assignments/"+early+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","OTHER")),owner.csrf());assertThat(ended.statusCode()).as(ended.body()).isEqualTo(200);
        now.set(start.plusSeconds(9*3600));var done=owner.post("/api/work-assignments/"+completed+"/completion","application/json","",owner.csrf());assertThat(done.statusCode()).as(done.body()).isEqualTo(200);
        // 다른 날짜 fixture를 추가할 수 있도록 테스트 시계만 되돌린다. 실제 시간 경과 검증은 아니다.
        now.set(start.minusSeconds(3600));return new Mixed(pending,historical);
    }
    private void withdraw(FarmAuthClient client,long app)throws Exception{var response=client.post("/api/me/applications/"+app+"/withdrawal","application/json","",client.csrf());assertThat(response.statusCode()).as(response.body()).isEqualTo(200);}
    private String closePath(long s){return "/api/job-postings/"+posting+"/schedules/"+s+"/recruitment-close";}
    private String allPath(long s){return "/api/job-postings/"+posting+"/schedules/"+s+"/work-cancellations";}
    private HttpResponse<String> preview(FarmAuthClient client,long s)throws Exception{return client.get(closePath(s)+"/preview");}
    private String targets(long s)throws Exception{var response=preview(owner,s);assertThat(response.statusCode()).as(response.body()).isEqualTo(200);return JsonPath.read(response.body(),"$.targetsVersion");}
    private static String key(){return UUID.randomUUID().toString();}
    private static String body(String version){return json(Map.of("expectedTargetsVersion",version));}
    private HttpResponse<String> close(FarmAuthClient client,long s,String key,String body)throws Exception{return client.post(closePath(s),"application/json",body,client.csrf(),key==null?Map.of():Map.of("Idempotency-Key",key));}
    private HttpResponse<String> selection(FarmAuthClient client,long app,FarmAuthClient.CsrfHeader csrf)throws Exception{return client.post("/api/job-postings/"+posting+"/schedules/"+schedule+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",1)),csrf);}
    private static void success(HttpResponse<String> response,long confirmed,long rejected){assertThat(response.statusCode()).as(response.body()).isEqualTo(200);assertThat(JsonPath.<String>read(response.body(),"$.recruitmentStatus")).isEqualTo("CLOSED");assertThat(number(response,"$.confirmedCount")).isEqualTo(confirmed);assertThat(number(response,"$.notSelectedCount")).isEqualTo(rejected);}
    private List<Object> workHistory(){return List.of(jdbc.queryForList("SELECT * FROM work_assignment ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change ORDER BY id"),jdbc.queryForList("SELECT * FROM work_change_version ORDER BY id"),jdbc.queryForList("SELECT * FROM insurance_change_stream ORDER BY worker_id"));}
    private List<Object> state(){var saved=new ArrayList<Object>();for(String table:List.of("job_posting","work_schedule","application","work_assignment","work_change","work_change_version","insurance_change_stream","farm_notification","recruitment_closure","recruitment_close_receipt","recruitment_close_request_lock"))saved.add(jdbc.queryForList("SELECT * FROM "+table+" ORDER BY "+(table.equals("insurance_change_stream")?"worker_id":table.equals("recruitment_close_request_lock")?"employer_id":"id")));return saved;}
    private Member account(MemberRole role){return members.saveAndFlush(new Member("close-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"모집 마감 통합 계정",role));}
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
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    private static void sameBody(HttpResponse<String> a,HttpResponse<String> b){assertThat(JsonPath.<Object>read(a.body(),"$")).isEqualTo(JsonPath.<Object>read(b.body(),"$"));}
    private static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);assertThat(JsonPath.<String>read(r.body(),"$.code")).isEqualTo(code);}
}
