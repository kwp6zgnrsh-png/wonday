package com.wonday.insurance.weather;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.wonday.insurance.member.WeatherBatchAccountService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest(properties = {
	"insurance.weather.service-key=test-only", "insurance.weather.schedule.enabled=true",
	"insurance.weather.schedule.resume-delay-ms=3600000", "insurance.claim-intake.enabled=true", "insurance.claim-intake.delay-ms=100",
	"spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_wdaily_${random.uuid}?createDatabaseIfNotExist=true"})
class WeatherDailyCollectionDatabaseTests {
	@Autowired WeatherDailyCollection runner;
	@Autowired WeatherBatchAccountService actor;
	@Autowired WeatherCollectionService collecting;
	@Autowired WeatherCollectionJobService querying;
	@Autowired WeatherCollectionJobRepository jobs;
	@Autowired WeatherCollectionAttemptRepository attempts;
	@Autowired WeatherCollectionRepository originals;
	@Autowired WeatherProperties properties;
	@Autowired JdbcTemplate jdbc;
	@Autowired org.springframework.context.ApplicationContext context;
	@Autowired WeatherDailyRequests requests;
	@MockitoBean com.wonday.insurance.platform.PlatformClaimEvents claimEvents;
	@MockitoBean RdaWeatherClient provider;
	@MockitoBean Clock clock;
	final LocalDate day=LocalDate.of(2026,11,27);
	@BeforeEach void prepare() {
		assertThat(jdbc.queryForObject("select database()",String.class)).startsWith("insurance_test_wdaily_");
		jdbc.update("delete from weather_daily_request");
		attempts.deleteAllInBatch(); jobs.deleteAllInBatch(); originals.deleteAllInBatch();
		jdbc.update("delete from member where login_id='__weather_collection_batch__'");
		when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:30:00Z"));
		when(claimEvents.pendingIds()).thenReturn(List.of());
		doAnswer(call -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			return new RdaWeatherClient.Batch(List.of("<weather/>") ,1);
		}).when(provider).observations(anyString(),any());
	}
	@Test void sameDailyRoundReusesAll46TicketsWithoutAnotherRemoteCall() {
		assertThat(runner.run().succeeded()).isEqualTo(46); assertThat(runner.run().succeeded()).isZero();
		assertThat(attempts.count()).isEqualTo(46); assertThat(originals.count()).isEqualTo(46); verify(provider,times(46)).observations(anyString(),any());
		verify(provider,never()).observations(eq("487915A001"),any());
		long system=actor.memberId(); long job=jdbc.queryForObject("select min(id) from weather_collection_job",Long.class);
		assertThat(querying.attempts(system,job,null,20).items()).allMatch(WeatherCollectionJobService.AttemptView::systemRequest);
	}
	@Test void oldShinbukPendingRequestsAreFinishedWithoutAnExternalCall() {
		long member = actor.memberId();
		requests.register(member, day, List.of("487915A001", "477802A001"));
		var result = runner.resume();
		assertThat(result.succeeded()).isEqualTo(2); assertThat(result.failed()).isEqualTo(2); assertThat(result.deferred()).isZero();
		verify(provider,never()).observations(eq("487915A001"),any());
		assertThat(jdbc.queryForObject("select count(*) from weather_daily_request where station_code='487915A001' and state='FAILED' and last_error_code='UNSUPPORTED_WEATHER_STATION' and finished_at is not null",Integer.class)).isEqualTo(2);
		assertThat(runner.resume().failed()).isZero();
	}
	@Test void oneFailureIsDurableAndCanBeRecoveredThroughExistingManualRetry() {
		doThrow(WeatherException.unavailable()).when(provider).observations("477802A001",day.minusDays(1));
		var result=runner.run(); assertThat(result.failed()).isEqualTo(1); assertThat(result.succeeded()).isEqualTo(45);
		long job=jdbc.queryForObject("select id from weather_collection_job where state='FAILED'",Long.class);
		doReturn(new RdaWeatherClient.Batch(List.of("<recovered/>"),1)).when(provider).observations("477802A001",day.minusDays(1));
		jdbc.update("insert into member(login_id,password_hash,name,role,nationality_type) values ('weather-test-admin','unused-hash','Admin','ADMIN','DOMESTIC') on duplicate key update id=id");
		long admin=jdbc.queryForObject("select id from member where login_id='weather-test-admin'",Long.class);
		collecting.retry(admin,job,UUID.randomUUID().toString());
		assertThat(jobs.findById(job).orElseThrow().getState()).isEqualTo(WeatherCollectionJob.State.SUCCEEDED);
		var history=querying.attempts(admin,job,null,20).items(); assertThat(history.get(0).systemRequest()).isFalse(); assertThat(history.get(1).systemRequest()).isTrue();
	}
	@Test void nextDayRefreshUsesNewTicketForThePreviousDaysIncompleteData() {
		runner.run(); when(clock.instant()).thenReturn(Instant.parse("2026-11-28T08:30:00Z")); runner.run();
		assertThat(attempts.count()).isEqualTo(92); verify(provider,times(92)).observations(anyString(),any());
		assertThat(jdbc.queryForObject("select attempt_count from weather_collection_job where station_code='477802A001' and observation_date='2026-11-27'",Integer.class)).isEqualTo(2);
	}
	@Test void overlappingServerInstancesUseTheSameKeysAndDoNotRepeatTheInFlightCall() throws Exception {
		var scope=mock(GyeonggiStations.class); when(scope.names()).thenReturn(Map.of("477802A001","Known station"));
		var firstRunner=new WeatherDailyCollection(scope,properties,actor,collecting,clock,requests); var secondRunner=new WeatherDailyCollection(scope,properties,actor,collecting,clock,requests);
		var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
		doAnswer(call -> {entered.countDown();assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();return new RdaWeatherClient.Batch(List.of("<source/>"),1);}).when(provider).observations("477802A001",day.minusDays(1));
		try(var pool=Executors.newFixedThreadPool(2)) {
			var first=pool.submit(firstRunner::run); assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
			try { var second=pool.submit(secondRunner::run); assertThat(second.get(10,TimeUnit.SECONDS).deferred()).isEqualTo(1); }
			finally {release.countDown();}
			first.get(10,TimeUnit.SECONDS);
		}
		assertThat(attempts.count()).isEqualTo(2); verify(provider,times(1)).observations("477802A001",day.minusDays(1));
		assertThat(jdbc.queryForObject("select count(*) from weather_daily_request where finished_at is null",Long.class)).isZero();
	}
	@Test void occupiedReservedIdentityCannotBePromotedOrUsed() {
		jdbc.update("insert into member(login_id,password_hash,name,role,nationality_type) values ('__weather_collection_batch__','worker-hash','Worker','WORKER','DOMESTIC')");
		assertThatThrownBy(runner::run).isInstanceOf(IllegalStateException.class);
		assertThat(jdbc.queryForObject("select role from member where login_id='__weather_collection_batch__'",String.class)).isEqualTo("WORKER"); verifyNoInteractions(provider);
	}
	@Test void externalCollectionUsesDedicatedSchedulerAndKeepsTheOriginalSchedulerAvailable() {
		Object daily=context.getBean("weatherDailyTaskScheduler");
		assertThat(context.getBean("taskScheduler")).isNotSameAs(daily);
		assertThat(((org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler)daily).getThreadNamePrefix()).isEqualTo("weather-daily-");
	}
	@Test void actualClaimIntakeCallbackRunsWhileWeatherResponseIsBlocked() throws Exception {
		var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var claimCallback=new CountDownLatch(1);
		doAnswer(call -> {entered.countDown();assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();return new RdaWeatherClient.Batch(List.of("<held/>"),1);})
			.when(provider).observations("477802A001",day.minusDays(1));
		doAnswer(call -> {if(entered.getCount()==0 && release.getCount()==1)claimCallback.countDown();return List.of();}).when(claimEvents).pendingIds();
		var scheduler=context.getBean("weatherDailyTaskScheduler",org.springframework.scheduling.TaskScheduler.class);
		var future=scheduler.schedule(context.getBean(WeatherDailyScheduler.class)::collect,Instant.now());
		try {assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();assertThat(claimCallback.await(3,TimeUnit.SECONDS)).isTrue();}
		finally {release.countDown();}
		future.get(15,TimeUnit.SECONDS);
	}
	@Test void manualConflictIsStoredAndResumesWithTheOriginalRoundAndKeyEvenAfterMidnight() throws Exception {
		String code="477802A001";var date=day.minusDays(1);long admin=manualAdmin();
		var scope=mock(GyeonggiStations.class);when(scope.names()).thenReturn(Map.of(code,"Known station"));
		var batch=new WeatherDailyCollection(scope,properties,actor,collecting,clock,requests);
		var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var calls=new java.util.concurrent.atomic.AtomicInteger();
		doAnswer(call -> {
			if(calls.incrementAndGet()==1) {entered.countDown();assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();return new RdaWeatherClient.Batch(List.of("<old/>"),1);}
			return new RdaWeatherClient.Batch(List.of("<latest/>"),1);
		}).when(provider).observations(code,date);
		String originalKey=WeatherDailyCollection.requestKey(day,code,date);
		try(var pool=Executors.newSingleThreadExecutor()) {
			var manual=pool.submit(() -> collecting.collect(admin,code,date,UUID.randomUUID().toString()));
			assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
			try {
				assertThat(batch.run().deferred()).isEqualTo(1);
				var pending=jdbc.queryForMap("select state,wait_reason,request_key from weather_daily_request where observation_date=?",date);
				assertThat(pending).containsEntry("state","WAITING").containsEntry("wait_reason","TARGET_BUSY").containsEntry("request_key",originalKey);
			} finally {release.countDown();}
			manual.get(10,TimeUnit.SECONDS);
		}
		when(clock.instant()).thenReturn(Instant.parse("2026-11-27T15:01:00Z"));
		var restarted=new WeatherDailyCollection(scope,properties,actor,collecting,clock,requests);
		assertThat(restarted.resume().succeeded()).isEqualTo(1);assertThat(restarted.resume().succeeded()).isZero();
		assertThat(calls.get()).isEqualTo(2);
		assertThat(jdbc.queryForMap("select state,run_date,request_key from weather_daily_request where observation_date=?",date))
			.containsEntry("state","SUCCEEDED").containsEntry("run_date",java.sql.Date.valueOf(day)).containsEntry("request_key",originalKey);
		long job=jdbc.queryForObject("select id from weather_collection_job where station_code=? and observation_date=?",Long.class,code,date);
		var history=querying.attempts(admin,job,null,20).items();assertThat(history).hasSize(2);assertThat(history.getFirst().systemRequest()).isTrue();
		long latest=jobs.findById(job).orElseThrow().getLastCollectionId();assertThat(originals.findById(latest).orElseThrow().getPayloadPagesJson()).contains("latest");
		assertThat(jdbc.queryForObject("select count(*) from weather_collection_attempt where request_key=?",Long.class,originalKey)).isEqualTo(1);
	}
	@Test void lateDeferralCannotReopenACompletedBatchRequest() {
		long member=actor.memberId();requests.register(member,day,List.of("477802A001"));long id=requests.pending(member).getFirst().id();
		requests.finish(id,true,null,null,null);requests.defer(id,"TARGET_BUSY","WEATHER_COLLECTION_IN_PROGRESS",1L,null);
		assertThat(jdbc.queryForObject("select state from weather_daily_request where id=?",String.class,id)).isEqualTo("SUCCEEDED");
	}
	private long manualAdmin() {
		jdbc.update("insert into member(login_id,password_hash,name,role,nationality_type) values ('manual-daily-test','unused','Admin','ADMIN','DOMESTIC') on duplicate key update id=id");
		return jdbc.queryForObject("select id from member where login_id='manual-daily-test'",Long.class);
	}
}
