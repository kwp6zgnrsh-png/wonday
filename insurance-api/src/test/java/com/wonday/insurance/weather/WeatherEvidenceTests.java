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
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.http.MediaType;

@SpringBootTest(properties={"insurance.weather.service-key=test-only","insurance.weather.manual.delay-ms=3600000",
    "spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_evidence_${random.uuid}?createDatabaseIfNotExist=true"})
@AutoConfigureMockMvc
class WeatherEvidenceTests {
    @Autowired WeatherEvidenceService evidence;
    @Autowired ManualWeatherBatchService batches;
    @Autowired ManualWeatherBatchWorker worker;
    @Autowired WeatherCollectionService collection;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean RdaWeatherClient provider;
    @MockitoBean Clock clock;
    final LocalDate date=LocalDate.of(2026,11,27);
    long admin;
    @BeforeEach void setup(){
        jdbc.update("delete from weather_manual_run");jdbc.update("delete from weather_daily_request");
        jdbc.update("delete from weather_collection_attempt");jdbc.update("delete from weather_collection_job");jdbc.update("delete from weather_collection");
        when(clock.instant()).thenReturn(Instant.parse("2026-11-28T09:00:00Z"));
        jdbc.update("insert into member(login_id,password_hash,name,role,nationality_type) values ('evidence-admin','unused','Admin','ADMIN','DOMESTIC') on duplicate key update id=id");
        admin=jdbc.queryForObject("select id from member where login_id='evidence-admin'",Long.class);
        when(provider.observations(anyString(),any())).thenAnswer(call->new RdaWeatherClient.Batch(List.of(xml(call.getArgument(0),call.getArgument(1))),2));
    }
    static String xml(String station,LocalDate date){return "<response><header><result_Code>200</result_Code></header><body><total_Count>2</total_Count><page_No>1</page_No><items>"
        +"<item><stn_Cd>"+station+"</stn_Cd><date>"+date+" 08:00</date><temp>-</temp><hum>80</hum><wind>2.4</wind><wn>99</wn><rn>0</rn></item>"
        +"<item><stn_Cd>"+station+"</stn_Cd><date>"+date+" 24:00</date><temp>oops</temp><hum>82</hum><wn>2.5</wn><rn>12.5</rn></item></items></body></response>";}
    @Test void readsSourceValuesNullQualityAndMidnightWithoutWritingOrCallingProvider(){
        var original=collection.collect(admin,"477802A001",date);
        clearInvocations(provider);
        var result=evidence.observations(admin,original.id());
        assertThat(result.observations()).hasSize(2);
        var first=result.observations().getFirst();assertThat(first.temperatureC()).isNull();assertThat(first.quality()).containsEntry("temp","MISSING");
        assertThat(first.rainfallMm()).isEqualByComparingTo("0");
        assertThat(first.windSpeedMs()).isEqualByComparingTo("2.4");
        assertThat(result.parserVersion()).isEqualTo("rda-source-view-v1");
        assertThat(result.observations().getLast().sourceObservedAt()).endsWith("24:00");
        assertThat(result.observations().getLast().observedAt().toInstant()).isEqualTo(date.atTime(15,0).toInstant(ZoneOffset.UTC));
        assertThat(result.observations().getLast().quality()).containsEntry("temp","INVALID");
        assertThat(jdbc.queryForObject("select count(*) from weather_observation",Integer.class)).isZero();
        assertThat(collection.detail(admin,original.id()).pages()).containsExactly(xml("477802A001",date));
        verifyNoInteractions(provider);
    }
    @Test void historyKeepsFailedAttemptsAfterRetryAndContainsNoFabricatedResponseEvents(){
        batches.start(admin,date,false);doThrow(WeatherException.unavailable()).when(provider).observations("477802A001",date);
        worker.resume();var failed=evidence.history(admin,date);
        assertThat(failed.events()).hasSize(92);assertThat(failed.events()).filteredOn(e->e.state().equals("FAILED")).hasSize(1);
        assertThat(failed.events()).extracting(WeatherEvidenceService.Event::state).containsOnly("STARTED","SUCCEEDED","FAILED");
        batches.start(admin,date,true);assertThat(evidence.history(admin,date).events()).containsAll(failed.events());
        doReturn(new RdaWeatherClient.Batch(List.of(xml("477802A001",date)),2)).when(provider).observations("477802A001",date);
        worker.resume();var after=evidence.history(admin,date);
        assertThat(after.events()).hasSize(94);assertThat(after.events()).containsAll(failed.events());
        assertThat(after.events()).filteredOn(e->e.state().equals("SUCCEEDED")).allSatisfy(e->{assertThat(e.collectionId()).isNotNull();assertThat(e.observationCount()).isEqualTo(2);});
        var target=batches.progress(admin,date).targets().stream().filter(t->t.stationCode().equals("477802A001")&&t.observationDate().equals(date)).findFirst().orElseThrow();
        assertThat(target.collectionId()).isNotNull();
        assertThat(evidence.history(admin,date.minusDays(10)).events()).isEmpty();
        assertThat(after.events()).noneMatch(e->e.stationCode().equals("487915A001"));
    }
    @Test void malformedArchiveIsAnExplicitErrorAndEmptySourceIsNotInvented(){
        doReturn(new RdaWeatherClient.Batch(List.of("<not-an-observation/>"),1)).when(provider).observations(anyString(),any());
        var id=collection.collect(admin,"477802A001",date).id();
        assertThatThrownBy(()->evidence.observations(admin,id)).isInstanceOf(WeatherException.class).hasMessageContaining("Archived observations");
        doReturn(new RdaWeatherClient.Batch(List.of("<response><header><result_Code>301</result_Code></header></response>"),0)).when(provider).observations(anyString(),any());
        var empty=collection.collect(admin,"411801A001",date);assertThat(evidence.observations(admin,empty.id()).observations()).isEmpty();
    }
    @Test void adjacentRoundsDoNotShareAttemptLogsAndEachKeepsItsOwnRetries(){
        String station="477802A001";
        batches.start(admin,date,false);
        doThrow(WeatherException.unavailable()).when(provider).observations(station,date);
        worker.resume();var first=evidence.history(admin,date);
        assertThat(first.events()).hasSize(92);
        assertThat(first.events()).filteredOn(e->e.state().equals("FAILED")).hasSize(1);
        doReturn(new RdaWeatherClient.Batch(List.of(xml(station,date)),2)).when(provider).observations(station,date);
        doThrow(WeatherException.unavailable()).when(provider).observations(station,date.plusDays(1));
        batches.start(admin,date.plusDays(1),false);worker.resume();
        var second=evidence.history(admin,date.plusDays(1));
        assertThat(second.events()).hasSize(92);
        assertThat(evidence.history(admin,date).events()).containsExactlyElementsOf(first.events());
        assertThat(second.events()).extracting(WeatherEvidenceService.Event::attemptId)
            .doesNotContainAnyElementsOf(first.events().stream().map(WeatherEvidenceService.Event::attemptId).toList());
        batches.start(admin,date,true);worker.resume();
        var retriedFirst=evidence.history(admin,date);
        assertThat(retriedFirst.events()).hasSize(94).containsAll(first.events());
        assertThat(evidence.history(admin,date.plusDays(1)).events()).containsExactlyElementsOf(second.events());
        doReturn(new RdaWeatherClient.Batch(List.of(xml(station,date.plusDays(1))),2)).when(provider).observations(station,date.plusDays(1));
        batches.start(admin,date.plusDays(1),true);worker.resume();
        assertThat(evidence.history(admin,date.plusDays(1)).events()).hasSize(94).containsAll(second.events());
        assertThat(evidence.history(admin,date).events()).containsExactlyElementsOf(retriedFirst.events());
        // 같은 관측일에 별도 관리자가 직접 실행한 시도도 이 회차에는 속하지 않는다.
        collection.collect(admin,station,date,UUID.randomUUID().toString());
        assertThat(evidence.history(admin,date).events()).containsExactlyElementsOf(retriedFirst.events());
    }
    @Test void keyMigrationBackfillsOnlyExplicitLinksAndIsRepeatable(){
        batches.start(admin,date,false);worker.resume();
        var original=evidence.history(admin,date);
        var target=jdbc.queryForObject("select id from weather_daily_request where run_date=? and station_code=? and observation_date=?",Long.class,date,"477802A001",date);
        // 마이그레이션 전 자료: 현재 키와 재사용한 last_attempt_id만 확인할 수 있다.
        jdbc.update("update weather_daily_request set request_key=? where id=?",UUID.randomUUID().toString(),target);
        jdbc.update("delete from weather_daily_request_key");
        var migration=new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
            new org.springframework.core.io.ClassPathResource("db/migration/R__record_weather_daily_request_keys.sql"));
        migration.execute(Objects.requireNonNull(jdbc.getDataSource()));
        migration.execute(Objects.requireNonNull(jdbc.getDataSource()));
        assertThat(jdbc.queryForObject("select count(*) from weather_daily_request_key",Integer.class)).isEqualTo(46);
        assertThat(evidence.history(admin,date).events()).containsExactlyElementsOf(original.events());
        var direct=collection.collect(admin,"477802A001",date,UUID.randomUUID().toString());
        var directAttempt=jdbc.queryForObject("select id from weather_collection_attempt where collection_id=? order by id desc limit 1",Long.class,direct.id());
        assertThat(evidence.history(admin,date).events()).containsExactlyElementsOf(original.events());
        // 다른 시도를 명시적으로 재사용한 결과만 추가로 허용한다.
        jdbc.update("update weather_daily_request set last_attempt_id=? where id=?",directAttempt,target);
        var reused=evidence.history(admin,date).events();
        assertThat(reused).hasSize(92).containsAll(original.events().stream()
            .filter(e->!e.stationCode().equals("477802A001")||!e.observationDate().equals(date)).toList());
        assertThat(reused).extracting(WeatherEvidenceService.Event::attemptId).contains(directAttempt);
    }
    @Test void endpointsRequireAdminReturnNoStoreAndRejectFutureDate() throws Exception {
        var session=login(true);
        var user=login(false);
        var original=collection.collect(admin,"477802A001",date);
        for(String path:List.of("/api/admin/weather/batches/history?date="+date,"/api/admin/weather/collections/"+original.id()+"/observations")){
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).session(user)).andExpect(status().isForbidden());
            mvc.perform(get(path).session(session)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        }
        mvc.perform(get("/api/admin/weather/batches/history").session(session).param("date","2027-01-01")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/weather/collections/999999/observations").session(session)).andExpect(status().isNotFound());
    }
    private MockHttpSession login(boolean isAdmin)throws Exception{
        String login="evidence-"+UUID.randomUUID();
        var body=mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"loginId\":\""+login+"\",\"password\":\"test-password\",\"name\":\"Fixture\"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id=((Number)JsonPath.read(body,"$.id")).longValue();if(isAdmin)jdbc.update("update member set role='ADMIN' where id=?",id);
        return (MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, "test-password")))
            .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
    }
}
