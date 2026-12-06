package com.wonday.insurance.weather;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties={"insurance.weather.service-key=test-only","insurance.weather.manual.delay-ms=3600000","insurance.weather.normalization.enabled=false"})
class WeatherReuseAndRefreshTests {
 @Autowired ManualWeatherBatchService batches;
 @Autowired ManualWeatherBatchWorker worker;
 @Autowired WeatherDailyCollection scheduled;
 @Autowired WeatherSourceReuse reuse;
 @Autowired WeatherEvidenceService evidence;
 @Autowired WeatherObservationNormalizer normalizer;
 @Autowired JdbcTemplate jdbc;
 @MockitoBean RdaWeatherClient provider;
 @MockitoBean Clock clock;
 final LocalDate date=LocalDate.of(2025,7,5);
 final String code="477802A001";
 long admin;
 @BeforeEach void prepare(){
  for(String table:List.of("weather_observation","weather_normalization_retry","weather_collection_normalization","weather_manual_refresh","weather_manual_run","weather_daily_request","weather_collection_attempt","weather_collection_job","weather_collection"))jdbc.update("delete from "+table);
  jdbc.update("insert into member(login_id,password_hash,name,role,nationality_type) values ('reuse-admin','unused','Admin','ADMIN','DOMESTIC') on duplicate key update role='ADMIN'");
  admin=jdbc.queryForObject("select id from member where login_id='reuse-admin'",Long.class);
  when(clock.instant()).thenReturn(Instant.parse("2026-12-07T09:00:00Z"));
  when(provider.observations(anyString(),any())).thenAnswer(c->source(c.getArgument(0),c.getArgument(1),144));
 }
 static RdaWeatherClient.Batch source(String code,LocalDate day,int size){
  var xml=new StringBuilder("<response><header><resultCode>200</resultCode></header><body><items>");
  for(int i=0;i<size;i++)xml.append("<item><stn_Cd>").append(code).append("</stn_Cd><date>").append(day).append(String.format(" %02d:%02d",i/6,i%6*10)).append("</date><temp>30</temp><hum>60</hum><wn>2</wn><wind>2</wind><rn>1</rn></item>");
  xml.append("</items><numOfRows>144</numOfRows><pageNo>1</pageNo><totalCount>").append(size).append("</totalCount></body></response>");
  return new RdaWeatherClient.Batch(List.of(xml.toString()),size);
 }
 long count(String table){return jdbc.queryForObject("select count(*) from "+table,Long.class);}
 @Test void adjacentRoundsReuse23CompleteSourcesWithoutNewRemoteCalls(){
  batches.start(admin,date,false);worker.resume();assertThat(batches.progress(admin,date).successRate()).isEqualTo(100);
  batches.start(admin,date.minusDays(1),false);worker.resume();
  var next=batches.progress(admin,date.minusDays(1));
  assertThat(next.successRate()).isEqualTo(100);assertThat(next.targets().stream().filter(ManualWeatherBatchService.Target::sourceReused).count()).isEqualTo(23);
  verify(provider,times(69)).observations(anyString(),any());assertThat(count("weather_collection")).isEqualTo(69);
  batches.start(admin,date,false);worker.resume();verify(provider,times(69)).observations(anyString(),any());
 }
 @Test void forceRefreshPreservesIdenticalSourcesAndReplayingRefreshKeyDoesNotCollectAgain(){
  batches.start(admin,date,false);worker.resume();long original=jdbc.queryForObject("select last_collection_id from weather_collection_job where station_code=? and observation_date=?",Long.class,code,date);
  String key=UUID.randomUUID().toString();batches.start(admin,date,false,true,key);
  assertThatThrownBy(()->batches.start(admin,date,false,true,UUID.randomUUID().toString())).isInstanceOf(WeatherException.class).extracting(e->((WeatherException)e).getCode()).isEqualTo("WEATHER_BATCH_IN_PROGRESS");
  worker.resume();assertThat(count("weather_collection")).isEqualTo(92);
  long latest=jdbc.queryForObject("select last_collection_id from weather_collection_job where station_code=? and observation_date=?",Long.class,code,date);
  assertThat(latest).isNotEqualTo(original);
  assertThat(jdbc.queryForObject("select payload_sha256 from weather_collection where id=?",String.class,latest)).isEqualTo(jdbc.queryForObject("select payload_sha256 from weather_collection where id=?",String.class,original));
  normalizer.normalize(original);normalizer.normalize(latest);
  assertThat(jdbc.queryForObject("select count(*) from weather_observation where source_collection_id in (?,?)",Long.class,original,latest)).isEqualTo(288);
  batches.start(admin,date,false,true,key);worker.resume();verify(provider,times(92)).observations(anyString(),any());
  assertThatThrownBy(()->batches.start(admin,date.minusDays(1),false,true,key)).isInstanceOf(WeatherException.class);
 }
 @Test void failedRefreshKeepsPreviouslyUsableSourceAndCreatesNoFailedRawSource(){
  batches.start(admin,date,false);worker.resume();long original=jdbc.queryForObject("select last_collection_id from weather_collection_job where station_code=? and observation_date=?",Long.class,code,date);
  doThrow(WeatherException.unavailable()).when(provider).observations(code,date);
  batches.start(admin,date,false,true,UUID.randomUUID().toString());worker.resume();
  assertThat(batches.progress(admin,date).failed()).isEqualTo(1);assertThat(count("weather_collection")).isEqualTo(91);
  assertThat(jdbc.queryForObject("select last_collection_id from weather_collection_job where station_code=? and observation_date=?",Long.class,code,date)).isEqualTo(original);
  assertThat(reuse.find(code,date,date).orElseThrow().collectionId()).isEqualTo(original);
 }
 @Test void incompleteAndEmptySourcesDoNotSuppressNeededCollection(){
  doReturn(source(code,date.minusDays(1),50)).when(provider).observations(code,date.minusDays(1));
  batches.start(admin,date,false);worker.resume();assertThat(reuse.find(code,date.minusDays(1),date.minusDays(1))).isEmpty();
  doReturn(source(code,date.minusDays(1),144)).when(provider).observations(code,date.minusDays(1));
  batches.start(admin,date.minusDays(1),false);worker.resume();
  verify(provider,times(2)).observations(code,date.minusDays(1));
  assertThat(batches.progress(admin,date.minusDays(1)).successRate()).isEqualTo(100);
 }
 @Test void earlyManualRoundStillRefreshesTodaysObservationsAt1730(){
  var today=LocalDate.of(2026,11,25);when(clock.instant()).thenReturn(Instant.parse("2026-11-25T03:00:00Z"));
  doAnswer(c->source(c.getArgument(0),today,73)).when(provider).observations(anyString(),eq(today));
  batches.start(admin,today,false);worker.resume();
  when(clock.instant()).thenReturn(Instant.parse("2026-11-25T08:30:00Z"));
  doAnswer(c->source(c.getArgument(0),today,144)).when(provider).observations(anyString(),eq(today));
  scheduled.run();assertThat(batches.progress(admin,today).successRate()).isEqualTo(100);
  verify(provider,times(69)).observations(anyString(),any());
 }
 @Test void reusedAttemptHistorySurvivesRefreshWithoutIncludingUnrelatedLaterRounds(){
  batches.start(admin,date,false);worker.resume();
  var previous=date.minusDays(1);batches.start(admin,previous,false);worker.resume();
  var borrowed=batches.progress(admin,previous).targets().stream().filter(ManualWeatherBatchService.Target::sourceReused).map(ManualWeatherBatchService.Target::attemptId).toList();
  assertThat(borrowed).hasSize(23);
  batches.start(admin,previous,false,true,UUID.randomUUID().toString());worker.resume();
  var before=evidence.history(admin,previous).events().stream().map(WeatherEvidenceService.Event::attemptId).distinct().toList();
  assertThat(before).containsAll(borrowed).hasSize(92);
  batches.start(admin,date.plusDays(1),false);worker.resume();
  assertThat(evidence.history(admin,previous).events().stream().map(WeatherEvidenceService.Event::attemptId).distinct().toList()).containsExactlyElementsOf(before);
 }

 @Test void retryFailedDoesNotRefreshOtherSuccessfulButIncompleteTargets(){
  doAnswer(c->source(c.getArgument(0),c.getArgument(1),50)).when(provider).observations(anyString(),any());
  doThrow(WeatherException.unavailable()).when(provider).observations(code,date);
  batches.start(admin,date,false);worker.resume();assertThat(batches.progress(admin,date).failed()).isEqualTo(1);
  doReturn(source(code,date,50)).when(provider).observations(code,date);
  batches.start(admin,date,true);worker.resume();verify(provider,times(47)).observations(anyString(),any());
  assertThat(batches.progress(admin,date).succeeded()).isEqualTo(46);
 }

}
