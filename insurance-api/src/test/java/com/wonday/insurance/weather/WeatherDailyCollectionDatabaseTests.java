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
	@MockitoBean RdaWeatherClient provider;
	@MockitoBean Clock clock;
	final LocalDate day=LocalDate.of(2026,11,27);
	@BeforeEach void prepare() {
		assertThat(jdbc.queryForObject("select database()",String.class)).startsWith("insurance_test_wdaily_");
		attempts.deleteAllInBatch(); jobs.deleteAllInBatch(); originals.deleteAllInBatch();
		jdbc.update("delete from member where login_id='__weather_collection_batch__'");
		when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:30:00Z"));
		doAnswer(call -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			return new RdaWeatherClient.Batch(List.of("<weather/>") ,1);
		}).when(provider).observations(anyString(),any());
	}
	@Test void sameDailyRoundReusesAll48TicketsWithoutAnotherRemoteCall() {
		assertThat(runner.run().succeeded()).isEqualTo(48); assertThat(runner.run().succeeded()).isEqualTo(48);
		assertThat(attempts.count()).isEqualTo(48); assertThat(originals.count()).isEqualTo(48); verify(provider,times(48)).observations(anyString(),any());
		long system=actor.memberId(); long job=jdbc.queryForObject("select min(id) from weather_collection_job",Long.class);
		assertThat(querying.attempts(system,job,null,20).items()).allMatch(WeatherCollectionJobService.AttemptView::systemRequest);
	}
	@Test void oneFailureIsDurableAndCanBeRecoveredThroughExistingManualRetry() {
		doThrow(WeatherException.unavailable()).when(provider).observations("477802A001",day.minusDays(1));
		var result=runner.run(); assertThat(result.failed()).isEqualTo(1); assertThat(result.succeeded()).isEqualTo(47);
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
		assertThat(attempts.count()).isEqualTo(96); verify(provider,times(96)).observations(anyString(),any());
		assertThat(jdbc.queryForObject("select attempt_count from weather_collection_job where station_code='477802A001' and observation_date='2026-11-27'",Integer.class)).isEqualTo(2);
	}
	@Test void overlappingServerInstancesUseTheSameKeysAndDoNotRepeatTheInFlightCall() throws Exception {
		var scope=mock(GyeonggiStations.class); when(scope.names()).thenReturn(Map.of("477802A001","Known station"));
		var firstRunner=new WeatherDailyCollection(scope,properties,actor,collecting,clock); var secondRunner=new WeatherDailyCollection(scope,properties,actor,collecting,clock);
		var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
		doAnswer(call -> {entered.countDown();assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();return new RdaWeatherClient.Batch(List.of("<source/>"),1);}).when(provider).observations("477802A001",day.minusDays(1));
		try(var pool=Executors.newFixedThreadPool(2)) {
			var first=pool.submit(firstRunner::run); assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
			try { var second=pool.submit(secondRunner::run); assertThat(second.get(10,TimeUnit.SECONDS).failed()).isEqualTo(1); }
			finally {release.countDown();}
			first.get(10,TimeUnit.SECONDS);
		}
		assertThat(attempts.count()).isEqualTo(2); verify(provider,times(1)).observations("477802A001",day.minusDays(1));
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
}
