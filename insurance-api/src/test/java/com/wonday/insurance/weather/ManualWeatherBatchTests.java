package com.wonday.insurance.weather;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import com.jayway.jsonpath.JsonPath;
import com.wonday.insurance.member.WeatherBatchAccountService;

@SpringBootTest(properties={"insurance.weather.service-key=test-only", "insurance.weather.manual.delay-ms=3600000",
    "spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_mweather_${random.uuid}?createDatabaseIfNotExist=true"})
@AutoConfigureMockMvc
class ManualWeatherBatchTests {
    @Autowired ManualWeatherBatchService batches;
    @Autowired ManualWeatherBatchWorker worker;
    @Autowired WeatherDailyCollection collection;
    @Autowired WeatherDailyRequests requests;
    @Autowired WeatherBatchAccountService actor;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean RdaWeatherClient provider;
    @MockitoBean Clock clock;
    final LocalDate date=LocalDate.of(2026,11,25);
    long admin;
    @BeforeEach void prepare() {
        jdbc.update("delete from weather_manual_run");jdbc.update("delete from weather_daily_request");
        jdbc.update("delete from weather_collection_attempt");jdbc.update("delete from weather_collection_job");jdbc.update("delete from weather_collection");
        when(clock.instant()).thenReturn(Instant.parse("2026-11-27T09:00:00Z"));
        jdbc.update("insert into member(login_id,password_hash,name,role,nationality_type) values ('batch-admin','unused','Admin','ADMIN','DOMESTIC') on duplicate key update id=id");
        admin=jdbc.queryForObject("select id from member where login_id='batch-admin'",Long.class);
        when(provider.observations(anyString(),any())).thenAnswer(call->WeatherReuseAndRefreshTests.source(call.getArgument(0),call.getArgument(1),144));
    }
    @Test void durableRunHas46TargetsAndRepeatedStartsDoNotCollectAgain() {
        assertThat(batches.progress(admin,date).state()).isEqualTo("NOT_STARTED");
        var first=batches.start(admin,date,false);
        assertThat(first.total()).isEqualTo(46);assertThat(first.pending()).isEqualTo(46);assertThat(first.successRate()).isZero();
        assertThat(first.asOf().toString()).isEqualTo("2026-11-25T18:00+09:00");
        verifyNoInteractions(provider);
        batches.start(admin,date,false);worker.resume();
        var done=batches.progress(admin,date);
        assertThat(done.succeeded()).isEqualTo(46);assertThat(done.successRate()).isEqualTo(100);
        assertThat(done.targets()).allSatisfy(target->{assertThat(target.jobId()).isNotNull();assertThat(target.attemptId()).isNotNull();});
        assertThat(done.targets()).noneMatch(t->t.stationCode().equals("487915A001"));
        batches.start(admin,date,false);worker.resume();verify(provider,times(46)).observations(anyString(),any());
        assertThat(jdbc.queryForObject("select count(*) from weather_manual_run",Integer.class)).isEqualTo(1);
    }
    @Test void realCommittedProgressIsReadableWhileRemoteRequestIsBlocked() throws Exception {
        batches.start(admin,date,false);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        doAnswer(call->{entered.countDown();assertThat(release.await(15,TimeUnit.SECONDS)).isTrue();return new RdaWeatherClient.Batch(List.of("<held/>"),1);})
            .when(provider).observations(anyString(),eq(date.minusDays(1)));
        try(var pool=Executors.newSingleThreadExecutor()) {
            var running=pool.submit(worker::resume);
            try {
                assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
                var progress=batches.progress(admin,date);
                assertThat(progress.running()).isEqualTo(1);assertThat(progress.pending()).isEqualTo(45);
                assertThat(progress.succeeded()).isZero();
                // 다른 인스턴스가 같은 회차를 시작해도 동일 대상의 원격 요청은 추가하지 않는다.
                batches.start(admin,date,false);
            } finally {release.countDown();}
            running.get(20,TimeUnit.SECONDS);
        }
        assertThat(batches.progress(admin,date).successRate()).isEqualTo(100);
    }
    @Test void failedTargetsAreVisibleAndOnlyFailedTargetsAreExplicitlyRetried() {
        batches.start(admin,date,false);
        doThrow(WeatherException.unavailable()).when(provider).observations("477802A001",date);
        worker.resume();var result=batches.progress(admin,date);
        assertThat(result.failed()).isEqualTo(1);assertThat(result.succeeded()).isEqualTo(45);
        assertThat(result.successRate()).isEqualTo(98);assertThat(result.state()).isEqualTo("COMPLETED_WITH_FAILURES");
        var stale=jdbc.queryForObject("select id from weather_daily_request where state='FAILED'",Long.class);
        var oldKey=jdbc.queryForObject("select request_key from weather_daily_request where id=?",String.class,stale);
        batches.start(admin,date,true);
        requests.finishRequest(new WeatherDailyRequests.Request(stale,date,"477802A001",date,oldKey),false,"OLD_FAILURE",null,null);
        assertThat(batches.progress(admin,date).pending()).isEqualTo(1);
        doReturn(new RdaWeatherClient.Batch(List.of("<recovered/>"),1)).when(provider).observations("477802A001",date);
        worker.resume();assertThat(batches.progress(admin,date).successRate()).isEqualTo(100);
        verify(provider,times(47)).observations(anyString(),any());
    }
    @Test void datesKeepIndependentRoundsAndWorkerWorksWithDailyScheduleDisabled() {
        batches.start(admin,date,false);batches.start(admin,date.minusDays(3),false);worker.resume();
        assertThat(batches.progress(admin,date).total()).isEqualTo(46);
        assertThat(batches.progress(admin,date.minusDays(3)).successRate()).isEqualTo(100);
        assertThat(jdbc.queryForObject("select count(*) from weather_daily_request",Integer.class)).isEqualTo(92);
    }
    @Test void dateAndCredentialsAreValidatedBeforeStarting() {
        assertThatThrownBy(()->batches.start(admin,date.plusYears(1),false)).isInstanceOf(WeatherException.class);
        var noKey=new ManualWeatherBatchService(mock(com.wonday.insurance.member.MemberAccessService.class),actor,mock(GyeonggiStations.class),requests,new WeatherProperties("unused",""),jdbc,clock);
        assertThatThrownBy(()->noKey.start(admin,date,false)).isInstanceOf(WeatherException.class);
        assertThat(jdbc.queryForObject("select count(*) from weather_manual_run",Integer.class)).isZero();verifyNoInteractions(provider);
    }
    @Test void scheduledCallbackRegistersTodayEvenWhileHistoricalManualCollectionIsBlocked() throws Exception {
        when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:29:00Z"));
        batches.start(admin,date,false);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        doAnswer(call->{entered.countDown();assertThat(release.await(30,TimeUnit.SECONDS)).isTrue();return new RdaWeatherClient.Batch(List.of("<historical/>"),1);})
            .when(provider).observations(eq("477802A001"),eq(date.minusDays(1)));
        try(var pool=Executors.newSingleThreadExecutor()) {
            var past=pool.submit(worker::resume);
            try {
                assertThat(entered.await(15,TimeUnit.SECONDS)).isTrue();
                when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:30:00Z"));
                new WeatherDailyScheduler(collection).collect();
                assertThat(jdbc.queryForObject("select count(*) from weather_daily_request where run_date='2026-11-27'",Integer.class)).isEqualTo(46);
            } finally {release.countDown();}
            past.get(30,TimeUnit.SECONDS);
        }
        new WeatherDailyScheduler(collection).resume();
        assertThat(batches.progress(admin,date).successRate()).isEqualTo(100);
        assertThat(batches.progress(admin,LocalDate.of(2026,11,27)).successRate()).isEqualTo(100);
        verify(provider,times(92)).observations(anyString(),any());
    }
    @ParameterizedTest
    @ValueSource(ints={0,1})
    void afternoonScheduleRefreshesOnlyCurrentDayAfterMorningManualCompletion(int morningCount) {
        LocalDate today=LocalDate.of(2026,11,27);
        when(clock.instant()).thenReturn(Instant.parse("2026-11-27T01:00:00Z"));
        doReturn(new RdaWeatherClient.Batch(List.of("<morning/>"),morningCount)).when(provider).observations(anyString(),eq(today));
        batches.start(admin,today,false);worker.resume();
        batches.start(admin,today,false);worker.resume();
        verify(provider,times(69)).observations(anyString(),any());
        when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:30:00Z"));
        doAnswer(call->WeatherReuseAndRefreshTests.source(call.getArgument(0),today,144)).when(provider).observations(anyString(),eq(today));
        new WeatherDailyScheduler(collection).collect();
        assertThat(jdbc.queryForObject("select count(*) from weather_collection where observation_date=? and observation_count=144",Integer.class,today)).isEqualTo(23);
        assertThat(batches.progress(admin,today).successRate()).isEqualTo(100);
        new WeatherDailyScheduler(collection).collect();batches.start(admin,today,false);worker.resume();
        verify(provider,times(92)).observations(anyString(),any());
        verify(provider,times(23)).observations(anyString(),eq(today.minusDays(1)));
        assertThat(jdbc.queryForObject("select count(*) from weather_collection_attempt",Integer.class)).isEqualTo(92);
    }
    @Test void historicalShinbukFailuresDoNotAffectProgressOrLoseTheirKeysAndReferences() {
        long system=actor.memberId();
        jdbc.update("insert into weather_collection_job(station_code,observation_date,state,attempt_count,created_at,updated_at) values ('487915A001',?,'FAILED',1,'2026-11-20','2026-11-20')",date);
        long job=jdbc.queryForObject("select id from weather_collection_job where station_code='487915A001'",Long.class);
        String retryKey=UUID.randomUUID().toString();
        jdbc.update("insert into weather_collection_attempt(job_id,attempt_number,requested_by_member_id,request_key,trigger_type,state,started_at,finished_at,error_code) values (?,1,?,?,'COLLECT','FAILED','2026-11-20','2026-11-20','WEATHER_SERVICE_UNAVAILABLE')",job,system,retryKey);
        long attempt=jdbc.queryForObject("select id from weather_collection_attempt where job_id=?",Long.class,job);
        requests.register(system,date,List.of("487915A001"));
        jdbc.update("update weather_daily_request set state='FAILED',last_job_id=?,last_attempt_id=?,last_error_code='UNSUPPORTED_WEATHER_STATION',finished_at='2026-11-20' where station_code='487915A001'",job,attempt);
        var before=jdbc.queryForList("select id,request_key,last_job_id,last_attempt_id,state,finished_at from weather_daily_request where station_code='487915A001' order by id");
        assertThat(before).hasSize(2);
        batches.start(admin,date,false);worker.resume();
        assertThat(batches.progress(admin,date).total()).isEqualTo(46);
        assertThat(batches.progress(admin,date).successRate()).isEqualTo(100);
        assertThat(batches.progress(admin,date).failed()).isZero();
        batches.start(admin,date,true);worker.resume();
        assertThat(jdbc.queryForList("select id,request_key,last_job_id,last_attempt_id,state,finished_at from weather_daily_request where station_code='487915A001' order by id")).isEqualTo(before);
        verify(provider,times(46)).observations(anyString(),any());verify(provider,never()).observations(eq("487915A001"),any());
    }
    @Test void apiRequiresRealAdminAndCsrfAndReturnsAcceptedProgress() throws Exception {
        var workerSession=login(false);var adminSession=login(true);
        mvc.perform(get("/api/admin/weather/batches").param("date",date.toString())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/weather/batches").session(workerSession).param("date",date.toString())).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/weather/batches").session(adminSession).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-25\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/weather/batches").session(adminSession).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-25\"}"))
            .andExpect(status().isAccepted()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.total").value(46));
        mvc.perform(get("/api/admin/weather/batches").session(adminSession).param("date",date.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.successRate").value(0));
    }
    private MockHttpSession login(boolean adminRole) throws Exception {
        var login="manual-"+UUID.randomUUID();
        var body=mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"loginId\":\""+login+"\",\"name\":\"Fixture\",\"password\":\"test-password\"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id=((Number)JsonPath.read(body,"$.id")).longValue();if(adminRole)jdbc.update("update member set role='ADMIN' where id=?",id);
        return (MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, "test-password")))
            .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
    }
}
