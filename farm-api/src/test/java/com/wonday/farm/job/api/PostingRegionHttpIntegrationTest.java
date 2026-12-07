package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import com.wonday.farm.auth.FarmPrincipal;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

// 실제 HTTP·Security·전용 MySQL로 검색 지역의 독립 버전과 기존 업무 자료 보존을 검증한다.
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="farm.insurance.service-token="+PostingRegionHttpIntegrationTest.TOKEN)
class PostingRegionHttpIntegrationTest extends FarmIntegrationTestSupport {
    static final String TOKEN="posting-region-integration-only-token";
    private static final String PASSWORD="posting-region-integration-only";
    @LocalServerPort int port;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager entities;
    @MockitoBean(name="jobClock") Clock jobClock;
    @MockitoBean(name="insuranceChangeClock") Clock changeClock;
    @MockitoBean(name="workCompletionClock") Clock completionClock;
    @MockitoBean(name="farmWonbankClock") Clock wonbankClock;
    @MockitoSpyBean PostingRegionApi regionApi;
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
            + "default_daily_wage,time_zone,work_group_id,latitude,longitude) VALUES (?,'지역 수정 통합 공고','검색 코드와 기존 이력 보존',"
            + "'TEST-CROP','경기도 이천시 가상 작업지',2,120000,'Asia/Seoul','OPEN_FIELD_HARVEST',37.123456,127.123456)",employer.getId());
        schedule=createSchedule(date);owner=login(employer);
        workerClient=login(worker);application=apply(workerClient,schedule);
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}







    @Test void legacyGetDoesNotInferRegionFromAddressOrChangeDatabase() throws Exception {
        var saved=snapshot();var result=owner.get(path());assertThat(result.statusCode()).as(result.body()).isEqualTo(200);assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(number(result,"$.version")).isZero();for(String field:List.of("provinceCode","districtCode","confirmedAt","source"))assertThat(JsonPath.<Object>read(result.body(),"$."+field)).as(field).isNull();
        assertThat(JsonPath.<String>read(result.body(),"$.workLocation")).isEqualTo("경기도 이천시 가상 작업지");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void confirmationUpdatesOnlyRegionAndSeparateVersionWithoutConditionsOrNotifications() throws Exception {
        var original=stablePosting();var history=businessHistory();var result=put(owner,0,"41","41500");success(result,"41","41500",1);
        assertThat(result.headers().firstValue("Cache-Control")).hasValue("no-store");assertThat(JsonPath.<String>read(result.body(),"$.source")).isEqualTo("EMPLOYER");
        assertThat(java.time.OffsetDateTime.parse(JsonPath.read(result.body(),"$.confirmedAt")).getOffset()).isEqualTo(ZoneOffset.UTC);
        LocalDateTime stored=jdbc.queryForObject("SELECT search_region_confirmed_at FROM job_posting WHERE id=?",LocalDateTime.class,posting);assertThat(stored).isNotNull();
        assertThat(count("SELECT COUNT(*) FROM job_posting WHERE id=? AND province_code='41' AND district_code='41500' AND search_region_version=1 AND search_region_source='EMPLOYER'",posting)).isEqualTo(1);
        assertThat(stablePosting()).isEqualTo(original);assertThat(businessHistory()).isEqualTo(history);
        var read=owner.get(path());success(read,"41","41500",1);assertThat(number(read,"$.jobPostingId")).isEqualTo(posting);
        // 확인 시각은 제품 코드의 실제 UTC 시계다. 테스트 jobClock과 같다고 단언하지 않는다.
        assertThat(java.time.OffsetDateTime.parse(JsonPath.read(read.body(),"$.confirmedAt")).toLocalDateTime()).isEqualTo(stored);
    }

    @Test void sameRegionReplayWithOldVersionKeepsPersistedConfirmationAndNoNewWrites() throws Exception {
        success(put(owner,0,"41","41500"),"41","41500",1);var first=owner.get(path());var saved=snapshot();var replay=put(owner,0,"41","41500");success(replay,"41","41500",1);sameBody(first,replay);assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void differentRegionNeedsCurrentVersionAndOldGetIsStableAfterConflict() throws Exception {
        success(put(owner,0,"41","41500"),"41","41500",1);var saved=snapshot();error(put(owner,0,"11","11110"),409,"SEARCH_REGION_VERSION_CONFLICT");assertThat(snapshot()).isEqualTo(saved);
        success(put(owner,1,"11","11110"),"11","11110",2);success(owner.get(path()),"11","11110",2);assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",schedule)).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"PENDING","CONFIRMED","CANCELLED","EARLY_ENDED","COMPLETED","CLOSED","REMOVED"})
    void regionCorrectionDoesNotRewriteExistingWorkApplicationsOrClosure(String status) throws Exception {
        if(List.of("CONFIRMED","CANCELLED","EARLY_ENDED","COMPLETED").contains(status)){
            long assignment=select(application,schedule);
            if(status.equals("CANCELLED"))assertThat(cancel(owner,assignment,weather("지역 보완 전 취소")).statusCode()).isEqualTo(200);
            if(status.equals("EARLY_ENDED")){now.set(start.plusSeconds(7200));var result=owner.post("/api/work-assignments/"+assignment+"/early-end","application/json",json(Map.of("actualEndAt",start.plusSeconds(3600).atOffset(ZoneOffset.ofHours(9)).toString(),"reasonCode","OTHER")),owner.csrf());assertThat(result.statusCode()).isEqualTo(200);}
            if(status.equals("COMPLETED")){now.set(start.plusSeconds(9*3600));assertThat(owner.post("/api/work-assignments/"+assignment+"/completion","application/json","",owner.csrf()).statusCode()).isEqualTo(200);}
        }
        if(status.equals("CLOSED"))closeRecruitment();
        if(status.equals("REMOVED")){var removed=owner.post(schedulePath()+"/cancel","application/json",json(Map.of("expectedTermsVersion",1)),owner.csrf());assertThat(removed.statusCode()).isEqualTo(200);}
        var history=businessHistory();var original=stablePosting();success(put(owner,0,"11","11110"),"11","11110",1);assertThat(businessHistory()).isEqualTo(history);assertThat(stablePosting()).isEqualTo(original);
    }

    @Test void earlierConditionAcknowledgementRemainsValidAndSelectionKeepsOriginalLocation() throws Exception {
        var request=Map.of("expectedTermsVersion",1,"workDate",date().toString(),"plannedStartAt",date().atTime(9,0).toString(),"plannedEndAt",date().atTime(18,0).toString());
        var updated=owner.put(schedulePath(),"application/json",json(request),owner.csrf());assertThat(updated.statusCode()).as(updated.body()).isEqualTo(200);
        var ack=workerClient.post("/api/me/applications/"+application+"/condition-confirmation","application/json",json(Map.of("termsVersion",2)),workerClient.csrf());assertThat(ack.statusCode()).isEqualTo(200);var history=businessHistory();
        success(put(owner,0,"11","11110"),"11","11110",1);assertThat(businessHistory()).isEqualTo(history);
        var selected=owner.post(schedulePath()+"/applications/"+application+"/selection","application/json",json(Map.of("termsVersion",2)),owner.csrf());assertThat(selected.statusCode()).as(selected.body()).isEqualTo(201);
        assertThat(count("SELECT COUNT(*) FROM work_assignment WHERE application_id=? AND agreed_terms_version=2 AND agreed_work_location='경기도 이천시 가상 작업지'",application)).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"unknownProvince","unknownDistrict","mismatch","provinceOnly"})
    void unknownOrMismatchedCatalogCodesCannotBeSaved(String kind) throws Exception {
        String province=kind.equals("unknownProvince")?"99":"41",district=switch(kind){case "unknownDistrict" -> "41999";case "mismatch" -> "11110";case "provinceOnly" -> "41";default -> "41500";};var saved=snapshot();
        error(put(owner,0,province,district),400,"INVALID_SEARCH_REGION");assertThat(snapshot()).isEqualTo(saved);
    }

    @ParameterizedTest @ValueSource(strings={"missingVersion","negativeVersion","stringVersion","falseConfirmation","missingConfirmation","missingDistrict"})
    void invalidRequestOrMissingConfirmationCannotChangeAnything(String invalid) throws Exception {
        var request=payload(0,"41","41500");switch(invalid){case "missingVersion" -> request.remove("expectedVersion");case "negativeVersion" -> request.put("expectedVersion",-1);case "stringVersion" -> request.put("expectedVersion","0");case "falseConfirmation" -> request.put("confirmed",false);case "missingConfirmation" -> request.remove("confirmed");case "missingDistrict" -> request.remove("districtCode");default -> throw new AssertionError(invalid);}
        var saved=snapshot();error(owner.put(path(),"application/json",json(request),owner.csrf()),400,"INVALID_SEARCH_REGION");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void exhaustedVersionRejectsChangeButSameRegionRemainsNoop() throws Exception {
        success(put(owner,0,"41","41500"),"41","41500",1);jdbc.update("UPDATE job_posting SET search_region_version=? WHERE id=?",Integer.MAX_VALUE,posting);var saved=snapshot();
        error(put(owner,Integer.MAX_VALUE,"11","11110"),409,"SEARCH_REGION_VERSION_EXHAUSTED");assertThat(snapshot()).isEqualTo(saved);success(put(owner,0,"41","41500"),"41","41500",Integer.MAX_VALUE);assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void ownerRoleCsrfAndMissingPostingProtectReadAndWrite() throws Exception {
        var saved=snapshot();assertThat(owner.put(path(),"application/json",json(payload(0,"41","41500")),null).statusCode()).isEqualTo(403);
        var other=login(account(MemberRole.EMPLOYER));error(other.get(path()),404,"JOB_POSTING_NOT_FOUND");error(put(other,0,"41","41500"),404,"JOB_POSTING_NOT_FOUND");
        assertThat(workerClient.get(path()).statusCode()).isEqualTo(403);assertThat(put(workerClient,0,"41","41500").statusCode()).isEqualTo(403);
        var anonymous=new FarmAuthClient(port);clients.add(anonymous);assertThat(anonymous.get(path()).statusCode()).isEqualTo(401);assertThat(put(anonymous,0,"41","41500").statusCode()).isEqualTo(401);
        String missing="/api/job-postings/"+(posting+1000000)+"/search-region";error(owner.get(missing),404,"JOB_POSTING_NOT_FOUND");error(owner.put(missing,"application/json",json(payload(0,"41","41500")),owner.csrf()),404,"JOB_POSTING_NOT_FOUND");assertThat(snapshot()).isEqualTo(saved);
    }

    @Test void confirmedCodeTakesPriorityOverOldAddressInWorkerProvinceSearch() throws Exception {
        success(put(owner,0,"11","11110"),"11","11110",1);
        var seoul=workerClient.get("/api/job-postings?page=0&size=20&regions=11");assertThat(seoul.statusCode()).as(seoul.body()).isEqualTo(200);assertThat(JsonPath.<List<Number>>read(seoul.body(),"$.jobPostings[*].jobPostingId").stream().map(Number::longValue).toList()).contains(posting);
        var gyeonggi=workerClient.get("/api/job-postings?page=0&size=20&regions=41");assertThat(gyeonggi.statusCode()).as(gyeonggi.body()).isEqualTo(200);assertThat(JsonPath.<List<Number>>read(gyeonggi.body(),"$.jobPostings[*].jobPostingId").stream().map(Number::longValue).toList()).doesNotContain(posting);
        assertThat(jdbc.queryForObject("SELECT work_location FROM job_posting WHERE id=?",String.class,posting)).isEqualTo("경기도 이천시 가상 작업지");
    }

    @Test void failureAfterRealRegionWriteFlushRollsBackRegionVersionAndConfirmation() throws Exception {
        var target=AopTestUtils.<PostingRegionApi>getUltimateTargetObject(regionApi);assertThat(mockingDetails(target).isSpy()).isTrue();var reached=new AtomicBoolean();var saved=snapshot();
        doAnswer(invocation->{invocation.callRealMethod();entities.flush();assertThat(count("SELECT COUNT(*) FROM job_posting WHERE id=? AND province_code='41' AND district_code='41500' AND search_region_version=1 AND search_region_confirmed_at IS NOT NULL",posting)).isEqualTo(1);reached.set(true);throw new IllegalStateException("test-only failure after real region flush");
        }).when(target).put(org.mockito.ArgumentMatchers.any(FarmPrincipal.class),org.mockito.ArgumentMatchers.eq(posting),org.mockito.ArgumentMatchers.any(PostingRegionApi.Update.class));
        assertThat(put(owner,0,"41","41500").statusCode()).isEqualTo(500);assertThat(reached).isTrue();assertThat(snapshot()).isEqualTo(saved);
        org.mockito.Mockito.reset(target);success(put(owner,0,"41","41500"),"41","41500",1);
    }

    @Test @Timeout(45) void concurrentDifferentRegionsHaveOneWinnerAndOneVersionConflict() throws Exception {
        var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.put(path(),"application/json",json(payload(0,"41","41500")),c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.put(path(),"application/json",json(payload(0,"11","11110")),c2);});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();var ra=a.get(20,TimeUnit.SECONDS);var rb=b.get(20,TimeUnit.SECONDS);assertThat(List.of(ra.statusCode(),rb.statusCode())).containsExactlyInAnyOrder(200,409);error(ra.statusCode()==409?ra:rb,409,"SEARCH_REGION_VERSION_CONFLICT");var winner=ra.statusCode()==200?ra:rb;
                assertThat(count("SELECT search_region_version FROM job_posting WHERE id=?",posting)).isEqualTo(1);assertThat(jdbc.queryForObject("SELECT district_code FROM job_posting WHERE id=?",String.class,posting)).isEqualTo(JsonPath.<String>read(winner.body(),"$.districtCode"));assertThat(count("SELECT terms_version FROM work_schedule WHERE id=?",schedule)).isEqualTo(1);
            }finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    @Test @Timeout(45) void concurrentSameRegionRequestsAreIdempotentWithoutDoubleVersionIncrement() throws Exception {
        var other=login(employer);var c1=owner.csrf();var c2=other.csrf();var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return owner.put(path(),"application/json",json(payload(0,"41","41500")),c1);});
            var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return other.put(path(),"application/json",json(payload(0,"41","41500")),c2);});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();success(a.get(20,TimeUnit.SECONDS),"41","41500",1);success(b.get(20,TimeUnit.SECONDS),"41","41500",1);assertThat(count("SELECT search_region_version FROM job_posting WHERE id=?",posting)).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM farm_notification WHERE kind='TERMS_CHANGED'")).isZero();}
            finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }

    private LocalDate date(){return start.atOffset(ZoneOffset.ofHours(9)).toLocalDate();}
    private String path(){return "/api/job-postings/"+posting+"/search-region";}
    private Map<String,Object> payload(int version,String province,String district){var m=new java.util.LinkedHashMap<String,Object>();m.put("expectedVersion",version);m.put("provinceCode",province);m.put("districtCode",district);m.put("confirmed",true);return m;}
    private HttpResponse<String> put(FarmAuthClient client,int version,String province,String district)throws Exception{return client.put(path(),"application/json",json(payload(version,province,district)),client.csrf());}
    private String schedulePath(){return "/api/job-postings/"+posting+"/schedules/"+schedule;}
    private static String key(){return UUID.randomUUID().toString();}
    private String applyPath(){return "/api/job-postings/"+posting+"/applications";}
    private HttpResponse<String> applyResponse(FarmAuthClient client,long s,String key)throws Exception{return client.post(applyPath(),"application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),client.csrf(),Map.of("Idempotency-Key",key));}
    private void closeRecruitment()throws Exception{String root=schedulePath()+"/recruitment-close";var preview=owner.get(root+"/preview");assertThat(preview.statusCode()).isEqualTo(200);var closed=owner.post(root,"application/json",json(Map.of("expectedTargetsVersion",JsonPath.<String>read(preview.body(),"$.targetsVersion"))),owner.csrf(),Map.of("Idempotency-Key",key()));assertThat(closed.statusCode()).as(closed.body()).isEqualTo(200);}
    private static void success(HttpResponse<String> r,String province,String district,int version){assertThat(r.statusCode()).as(r.body()).isEqualTo(200);assertThat(JsonPath.<String>read(r.body(),"$.provinceCode")).isEqualTo(province);assertThat(JsonPath.<String>read(r.body(),"$.districtCode")).isEqualTo(district);assertThat(number(r,"$.version")).isEqualTo(version);}
    private Map<String,Object> stablePosting(){var row=jdbc.queryForMap("SELECT * FROM job_posting WHERE id=?",posting);for(String field:List.of("province_code","district_code","search_region_version","search_region_confirmed_at","search_region_source","updated_at"))row.remove(field);return row;}
    private List<Object> businessHistory(){var saved=new ArrayList<Object>();for(String table:List.of("work_schedule","work_schedule_revision","application","work_assignment","work_change","work_change_version","insurance_change_stream","recruitment_closure","recruitment_close_receipt","application_condition_acknowledgement","farm_notification","application_receipt"))saved.add(jdbc.queryForList("SELECT * FROM "+table+" ORDER BY "+(table.equals("insurance_change_stream")?"worker_id":"id")));return saved;}
    private List<Object> snapshot(){return List.of(jdbc.queryForList("SELECT * FROM job_posting ORDER BY id"),businessHistory());}
    private Member account(MemberRole role){return members.saveAndFlush(new Member("region-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"일정 수정 통합 계정",role));}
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
