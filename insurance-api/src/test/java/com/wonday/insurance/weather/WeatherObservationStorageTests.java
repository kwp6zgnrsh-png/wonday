package com.wonday.insurance.weather;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.wonday.insurance.weather.WeatherObservationParserTests.*;
import static com.wonday.insurance.weather.WeatherObservationParserTests.DATE;
import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.AopTestUtils;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_wobs_${random.uuid}?createDatabaseIfNotExist=true",
	"insurance.weather.normalization.enabled=true", "insurance.weather.normalization.delay-ms=3600000",
	"insurance.claim-intake.enabled=true", "insurance.claim-intake.delay-ms=100"})
@AutoConfigureMockMvc
class WeatherObservationStorageTests {
	@Autowired WeatherObservationNormalizer normalizer;
	@MockitoSpyBean WeatherCollectionRepository originals;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper json;
	@Autowired MockMvc mvc;
	@Autowired WeatherNormalizationQueue queue;
	@Autowired org.springframework.context.ApplicationContext context;
	@Autowired org.springframework.transaction.PlatformTransactionManager transactions;
	@TestBean(methodName = "claimEventsFixture", enforceOverride = true)
	com.wonday.insurance.platform.PlatformClaimEvents claimEvents;
	@MockitoSpyBean WeatherObservationParser parser;
	@MockitoBean Clock clock;
	@MockitoBean RdaWeatherClient provider;
	private java.util.concurrent.atomic.AtomicReference<Runnable> claimIntakeObservation;

	// 빈 교체 단계에서 기본 Answer까지 설정한다. 스케줄러 시작 뒤 stubbing/reset은 하지 않는다.
	static com.wonday.insurance.platform.PlatformClaimEvents claimEventsFixture() {
		return mock(com.wonday.insurance.platform.PlatformClaimEvents.class, new ClaimIntakeAnswer());
	}
	static final class ClaimIntakeAnswer implements org.mockito.stubbing.Answer<Object> {
		private final java.util.concurrent.atomic.AtomicReference<Runnable> observation = new java.util.concurrent.atomic.AtomicReference<>();
		@Override public Object answer(org.mockito.invocation.InvocationOnMock call) throws Throwable {
			if (call.getMethod().getName().equals("pendingIds") && call.getMethod().getParameterCount() == 0) {
				var callback = observation.get();
				if (callback != null) callback.run();
				return List.<Long>of();
			}
			return RETURNS_DEFAULTS.answer(call);
		}
	}

	@BeforeEach void prepare() {
		assertThat(jdbc.queryForObject("select database()",String.class)).startsWith("insurance_test_wobs_");
		jdbc.update("delete from weather_normalization_retry");
		jdbc.update("delete from weather_collection_normalization");jdbc.update("delete from weather_observation");
		jdbc.update("delete from weather_collection_attempt");jdbc.update("delete from weather_collection_job");originals.deleteAllInBatch();
		when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:30:00.123456789Z"));
		// Answer는 컨텍스트 수명 동안 고정하고, 각 테스트는 관찰 콜백만 교체한다.
		com.wonday.insurance.platform.PlatformClaimEvents claimEventsMock = AopTestUtils.getUltimateTargetObject(claimEvents);
		var details = mockingDetails(claimEventsMock);
		assertThat(details.isMock()).isTrue();
		var answer = details.getMockCreationSettings().getDefaultAnswer();
		assertThat(answer).isInstanceOf(ClaimIntakeAnswer.class);
		claimIntakeObservation = ((ClaimIntakeAnswer) answer).observation;
		claimIntakeObservation.set(null);
	}
	@AfterEach void clearClaimIntakeObservation() {
		if (claimIntakeObservation != null) claimIntakeObservation.set(null);
	}
	@Test void writesTypedValuesQualityUtcAndSourceWithoutChangingRawPayload() {
		String xml=page(item("08:00","<temp>32</temp><hum>80</hum><wn>2</wn><rn>-</rn><unknown>preserve</unknown>"));
		long id=archive(DATE,1,xml);var status=normalizer.normalize(id);
		assertThat(status.state()).isEqualTo("SUCCEEDED");assertThat(status.rowCount()).isEqualTo(1);
		var row=jdbc.queryForMap("select * from weather_observation where source_collection_id=?",id);
		assertThat(row.get("observed_at")).isEqualTo(LocalDateTime.parse("2026-11-26T23:00:00"));
		assertThat(row.get("rainfall_mm")).isNull();assertThat(row.get("quality_status")).isEqualTo("INCOMPLETE");
		assertThat(row.get("normalization_version")).isEqualTo("rda-tenmin-v1");
		assertThat(String.valueOf(row.get("value_quality_json"))).contains("MISSING");
		assertThat(originals.findById(id).orElseThrow().getPayloadPagesJson()).contains("preserve");verifyNoInteractions(provider);
	}
	@Test void repeatedAndConcurrentNormalizationWritesOnlyOneSet() throws Exception {
		long id=archive(DATE,1,page(item("08:00","<rn>2</rn>")));
		var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var secondEntered=new CountDownLatch(1);
		var lockCalls=new java.util.concurrent.atomic.AtomicInteger();
		// Spring Data의 쿼리 메서드는 추상 메서드다. 실제 저장소 프록시로 위임하는 원래 Answer를 유지한다.
		var repositoryAnswer=mockingDetails(originals).getMockCreationSettings().getDefaultAnswer();
		doAnswer(call -> {if(lockCalls.incrementAndGet()==2)secondEntered.countDown();return repositoryAnswer.answer(call);}).when(originals).lockById(id);
		doAnswer(call -> {entered.countDown();assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();return call.callRealMethod();})
			.when(parser).parse(anyString(),any(),anyInt(),anyList());
		try(var pool=Executors.newFixedThreadPool(2)) {
			var first=pool.submit(() -> normalizer.normalize(id)); assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
			var second=pool.submit(() -> normalizer.normalize(id));
			assertThat(secondEntered.await(5,TimeUnit.SECONDS)).isTrue();
			try {assertThatThrownBy(() -> second.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);verify(parser,times(1)).parse(anyString(),any(),anyInt(),anyList());}
			finally {release.countDown();}
			assertThat(first.get(10,TimeUnit.SECONDS).state()).isEqualTo("SUCCEEDED");assertThat(second.get(10,TimeUnit.SECONDS).state()).isEqualTo("SUCCEEDED");
		}
		normalizer.normalize(id);assertThat(count()).isEqualTo(1);verify(parser,times(1)).parse(anyString(),any(),anyInt(),anyList());
	}
	@Test void correctionAndLegacyRowsAreRetainedAndEachSourceCanBeSelectedExplicitly() {
		long a=archive(DATE,1,page(item("08:00","<rn>2</rn>")));long b=archive(DATE,1,page(item("08:00","<rn>3</rn>")));
		jdbc.update("insert into weather_observation(station_id,observed_at,rainfall_mm,quality_status) values (?, '2026-11-26 23:00:00', 9, 'ORIGINAL')",station());
		normalizer.normalize(a);normalizer.normalize(b);normalizer.normalize(a);
		assertThat(count()).isEqualTo(3);
		assertThat(jdbc.queryForObject("select rainfall_mm from weather_observation where source_collection_id=?",java.math.BigDecimal.class,a)).isEqualByComparingTo("2");
		assertThat(jdbc.queryForObject("select rainfall_mm from weather_observation where normalization_version='legacy'",java.math.BigDecimal.class)).isEqualByComparingTo("9");
	}
	@Test void midnightFromDifferentSourceDatesDoesNotOverwriteCumulativeRain() {
		long a=archive(DATE,1,page(item("24:00","<rn>20</rn>")));
		long b=archive(DATE.plusDays(1),1,page(item("00:00","<rn>0</rn>")).replace(DATE.toString(),DATE.plusDays(1).toString()));
		normalizer.normalize(a);normalizer.normalize(b);assertThat(count()).isEqualTo(2);
		assertThat(jdbc.queryForList("select distinct observed_at from weather_observation")).hasSize(1);
		assertThat(jdbc.queryForList("select rainfall_mm from weather_observation order by source_collection_id",java.math.BigDecimal.class))
			.usingComparatorForType(java.math.BigDecimal::compareTo,java.math.BigDecimal.class).containsExactly(new java.math.BigDecimal("20"),java.math.BigDecimal.ZERO);
	}
	@Test void badPayloadFailsOnlyNormalizationAndKeepsOriginalForInspection() {
		long id=archive(DATE,1,"<malformed>");var result=normalizer.normalize(id);
		assertThat(result.state()).isEqualTo("FAILED");assertThat(result.errorCode()).isEqualTo("INVALID_WEATHER_OBSERVATION_SOURCE");
		assertThat(count()).isZero();assertThat(originals.findById(id)).isPresent();normalizer.normalize(id);
		verify(parser,times(1)).parse(anyString(),any(),anyInt(),anyList());
	}
	@Test void emptyOriginalIsSuccessfulWithNoInventedWeatherRows() {
		long id=archive(DATE,0,"<response><header><result_Code>301</result_Code></header></response>");
		var result=normalizer.normalize(id);assertThat(result.state()).isEqualTo("SUCCEEDED");assertThat(result.rowCount()).isZero();assertThat(count()).isZero();
	}
	@Test void missingStationKeepsSourceAndRecordsFailureWithoutInventingCoordinates() {
		long id=originals.saveAndFlush(new WeatherCollection("UNKNOWN",DATE,1,UUID.randomUUID().toString().replace("-",""),
			json.writeValueAsString(List.of(page(item("08:00","<wn>2</wn>")).replace(CODE,"UNKNOWN"))),LocalDateTime.parse("2026-11-27T08:30:00"))).getId();
		var result=normalizer.normalize(id);assertThat(result.state()).isEqualTo("FAILED");assertThat(result.errorCode()).isEqualTo("WEATHER_OBSERVATION_STATION_NOT_FOUND");
		assertThat(originals.findById(id)).isPresent();assertThat(count()).isZero();
	}
	@Test void databaseFailureRollsBackAllRowsAndCanBeRetriedFromTheSameOriginal() {
		long id=archive(DATE,2,page(item("08:00","<rn>1</rn>"),item("08:10","<rn>2</rn>")));
		jdbc.execute("create trigger reject_second_weather before insert on weather_observation for each row begin if NEW.source_observed_at like '%08:10' then signal sqlstate '45000' set message_text='test-only storage failure'; end if; end");
		try {assertThatThrownBy(() -> normalizer.normalize(id)).isInstanceOf(org.springframework.dao.DataAccessException.class);}
		finally {jdbc.execute("drop trigger reject_second_weather");}
		assertThat(count()).isZero();assertThat(jdbc.queryForObject("select count(*) from weather_collection_normalization",Long.class)).isZero();
		assertThat(originals.findById(id)).isPresent();assertThat(normalizer.normalize(id).rowCount()).isEqualTo(2);
	}
	@Test void workerProcessesArchivedRowsOnlyAndDoesNotKeepRetryingPermanentFailures() {
		long bad=archive(DATE,1,"<bad");long good=archive(DATE,1,page(item("08:00","<temp>30</temp>")));
		var worker=new WeatherObservationWorker(queue,normalizer);worker.run();worker.run();
		assertThat(jdbc.queryForObject("select count(*) from weather_collection_normalization",Long.class)).isEqualTo(2);
		assertThat(count()).isEqualTo(1);verify(parser,times(2)).parse(anyString(),any(),anyInt(),anyList());verifyNoInteractions(provider);
	}
	@Test void adminOnlyStatusRetryAndCsrfKeepReadAndWriteBoundaries() throws Exception {
		long id=archive(DATE,1,page(item("08:00","<temp>30</temp>")));String path="/api/admin/weather/collections/"+id+"/normalization";
		mvc.perform(get(path)).andExpect(status().isUnauthorized());
		var worker=account(false);mvc.perform(get(path).session(worker.session())).andExpect(status().isForbidden());
		mvc.perform(post(path).session(worker.session()).with(csrf())).andExpect(status().isForbidden());
		var admin=account(true);mvc.perform(get(path).session(admin.session())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
			.andExpect(jsonPath("$.state").value("PENDING"));
		mvc.perform(post(path).session(admin.session())).andExpect(status().isForbidden());
		mvc.perform(post(path).session(admin.session()).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("SUCCEEDED"))
			.andExpect(jsonPath("$.normalizedAt").value("2026-11-27T17:30:00.123456+09:00"));
		jdbc.update("update member set role='WORKER' where id=?",admin.id());
		mvc.perform(get(path).session(admin.session())).andExpect(status().isForbidden());mvc.perform(post(path).session(admin.session()).with(csrf())).andExpect(status().isForbidden());
	}
	@Test void explicitRetryReprocessesFailedSourcesButNotSuccessfulOnes() throws Exception {
		long id=archive(DATE,1,"<bad");normalizer.normalize(id);var admin=account(true);
		normalizer.retry(admin.id(),id);verify(parser,times(2)).parse(anyString(),any(),anyInt(),anyList());
		assertThatThrownBy(() -> normalizer.normalize(Long.MAX_VALUE)).isInstanceOf(WeatherException.class);
	}
	@Test void persistentLatestFailuresDoNotStarveOldSourcesOrLoseTheirScheduledRetries() {
		long healthy=archive(DATE,1,page(item("08:00","<temp>30</temp>")));
		var bad=new java.util.ArrayList<Long>();
		for(int i=0;i<20;i++)bad.add(archive(DATE,1,page(item("08:00","<rn>1</rn>"))));
		String ids=bad.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
		jdbc.execute("create trigger reject_retry_sources before insert on weather_observation for each row begin if NEW.source_collection_id in ("+ids+") then signal sqlstate '45000' set message_text='test-only storage failure'; end if; end");
		try {
			var worker=new WeatherObservationWorker(queue,normalizer);worker.run();worker.run();
			assertThat(jdbc.queryForObject("select state from weather_collection_normalization where collection_id=?",String.class,healthy)).isEqualTo("SUCCEEDED");
			assertThat(count()).isEqualTo(1);
			assertThat(jdbc.queryForObject("select count(*) from weather_normalization_retry where storage_failure_count=1 and next_attempt_at is not null",Integer.class)).isEqualTo(20);
			when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:30:59.123456789Z"));worker.run();
			assertThat(jdbc.queryForObject("select sum(storage_failure_count) from weather_normalization_retry",Long.class)).isEqualTo(20);
			// 새 원본이 처리량만큼 유입돼도 이미 예정된 재시도와 오래 기다린 원본을 순회한다.
			when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:31:01.123456789Z"));
			for(int i=0;i<20;i++)archive(DATE,1,page(item("08:00","<temp>31</temp>")));
			worker.run();
			assertThat(jdbc.queryForObject("select count(*) from weather_normalization_retry where storage_failure_count=2",Integer.class)).isEqualTo(20);
			worker.run();assertThat(count()).isEqualTo(21);
		} finally {jdbc.execute("drop trigger reject_retry_sources");}
	}
	@Test void pendingStatusExposesStorageFailureAndTheNextAttemptInGmt9() throws Exception {
		long id=archive(DATE,1,page(item("08:00","<temp>30</temp>")));var ticket=queue.claim(id);assertThat(ticket).isNotNull();queue.failed(ticket,"WEATHER_OBSERVATION_STORAGE_UNAVAILABLE");
		var admin=account(true);mvc.perform(get("/api/admin/weather/collections/"+id+"/normalization").session(admin.session()))
			.andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PENDING"))
			.andExpect(jsonPath("$.storageFailureCount").value(1)).andExpect(jsonPath("$.nextAttemptAt").value("2026-11-27T17:31:00.123456+09:00"))
			.andExpect(jsonPath("$.lastStorageErrorCode").value("WEATHER_OBSERVATION_STORAGE_UNAVAILABLE"));
		normalizer.retry(admin.id(),id);
		mvc.perform(get("/api/admin/weather/collections/"+id+"/normalization").session(admin.session()))
			.andExpect(jsonPath("$.state").value("SUCCEEDED")).andExpect(jsonPath("$.storageFailureCount").value(1))
			.andExpect(jsonPath("$.nextAttemptAt").isEmpty()).andExpect(jsonPath("$.lastStorageErrorCode").isEmpty());
		queue.failed(ticket,"WEATHER_OBSERVATION_STORAGE_UNAVAILABLE");assertThat(jdbc.queryForObject("select completed_at from weather_normalization_retry where collection_id=?",LocalDateTime.class,id)).isNotNull();
	}
	@Test void claimedWorkIsRecoveredAfterItsLeaseAndCannotBeClaimedTwice() {
		long id=archive(DATE,1,page(item("08:00","<rn>1</rn>")));
		var first=queue.claim(id);assertThat(first).isNotNull();assertThat(queue.claim(id)).isNull();assertThat(queue.due()).doesNotContain(id);
		when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:32:00.123456789Z"));
		assertThat(queue.due()).contains(id);var second=queue.claim(id);assertThat(second).isNotNull();
		queue.failed(first,"WEATHER_OBSERVATION_STORAGE_UNAVAILABLE");assertThat(jdbc.queryForObject("select storage_failure_count from weather_normalization_retry where collection_id=?",Integer.class,id)).isZero();
		normalizer.normalize(id);queue.failed(second,"WEATHER_OBSERVATION_STORAGE_UNAVAILABLE");assertThat(queue.due()).doesNotContain(id);
	}
	@Test void sourceLockWaitIsBoundedAndDoesNotDelayTheActualClaimIntakeSchedule() throws Exception {
		long id=archive(DATE,1,page(item("08:00","<temp>30</temp>")));
		var entered=new CountDownLatch(1);var claimCallback=new CountDownLatch(1);var waiting=new java.util.concurrent.atomic.AtomicBoolean();
		var answer=mockingDetails(originals).getMockCreationSettings().getDefaultAnswer();
		doAnswer(call -> {waiting.set(true);entered.countDown();try{return answer.answer(call);}finally{waiting.set(false);}}).when(originals).lockById(id);
		var scheduler=context.getBean("weatherNormalizationTaskScheduler",org.springframework.scheduling.TaskScheduler.class);
		assertThat(context.getBean("taskScheduler")).isNotSameAs(scheduler);
		var scheduled=new java.util.concurrent.atomic.AtomicReference<ScheduledFuture<?>>();
		claimIntakeObservation.set(() -> { if(waiting.get())claimCallback.countDown(); });
		try {
			new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status -> {
				jdbc.queryForObject("select id from weather_collection where id=? for update",Long.class,id);
				scheduled.set(scheduler.schedule(context.getBean(WeatherObservationWorker.class)::run,Instant.now()));
				try {
					assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
					assertThat(claimCallback.await(5,TimeUnit.SECONDS)).isTrue();
					scheduled.get().get(8,TimeUnit.SECONDS);
				} catch(Exception error) {throw new RuntimeException(error);}
				assertThat(jdbc.queryForObject("select storage_failure_count from weather_normalization_retry where collection_id=?",Integer.class,id)).isEqualTo(1);
				assertThat(jdbc.queryForObject("select last_error_code from weather_normalization_retry where collection_id=?",String.class,id)).isEqualTo("WEATHER_OBSERVATION_LOCK_TIMEOUT");
				assertThat(count()).isZero();
			});
		} finally {
			try { if(scheduled.get()!=null)scheduled.get().get(10,TimeUnit.SECONDS); }
			finally { claimIntakeObservation.set(null); }
		}
		when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:31:00.123456789Z"));
		context.getBean(WeatherObservationWorker.class).run();assertThat(count()).isEqualTo(1);
	}
	private long archive(LocalDate date,int count,String xml) {
		return originals.saveAndFlush(new WeatherCollection(CODE,date,count,UUID.randomUUID().toString().replace("-",""),json.writeValueAsString(List.of(xml)),
			LocalDateTime.ofInstant(clock.instant(),java.time.ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS))).getId();
	}
	private long count(){return jdbc.queryForObject("select count(*) from weather_observation",Long.class);}
	private long station(){return jdbc.queryForObject("select id from weather_station where provider='RDA' and station_code=?",Long.class,CODE);}
	private Account account(boolean admin) throws Exception {
		String login="weather-norm-"+UUID.randomUUID();
		String result=mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"loginId\":\""+login+"\",\"name\":\"Weather fixture\",\"password\":\"test-password\"}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		long id=((Number)JsonPath.read(result,"$.id")).longValue();if(admin)jdbc.update("update member set role='ADMIN' where id=?",id);
		var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, "test-password"))).andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
		return new Account(id,session);
	}
	record Account(long id,MockHttpSession session) {}
}
