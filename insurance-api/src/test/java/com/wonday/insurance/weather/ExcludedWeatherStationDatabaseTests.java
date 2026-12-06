package com.wonday.insurance.weather;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import com.wonday.insurance.member.WeatherBatchAccountService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"insurance.weather.service-key=test-only",
	"spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_shinbuk_${random.uuid}?createDatabaseIfNotExist=true"})
@AutoConfigureMockMvc
class ExcludedWeatherStationDatabaseTests {
	static final String CODE="487915A001", JOBS="/api/admin/weather/collection-jobs", SOURCES="/api/admin/weather/collections";
	static final LocalDate DAY=LocalDate.of(2026,11,27);
	@Autowired JdbcTemplate jdbc;
	@Autowired MockMvc mvc;
	@Autowired WeatherDailyCollection runner;
	@Autowired WeatherDailyRequests requests;
	@Autowired WeatherCollectionService collecting;
	@Autowired WeatherCollectionJobWriter writer;
	@Autowired WeatherBatchAccountService actor;
	@MockitoSpyBean GyeonggiStations scope;
	@MockitoBean RdaWeatherClient provider;
	@MockitoBean Clock clock;

	@BeforeEach void prepare() {
		assertThat(jdbc.queryForObject("select database()",String.class)).startsWith("insurance_test_shinbuk_");
		jdbc.update("delete from weather_daily_request"); jdbc.update("delete from weather_collection_attempt");
		jdbc.update("delete from weather_collection_job"); jdbc.update("delete from weather_collection");
		when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:30:00Z"));
		when(provider.observations(anyString(),any())).thenReturn(new RdaWeatherClient.Batch(List.of("<legacy/>"),1));
		// 배포 전 허용됐던 요청을 실제 서비스·트랜잭션으로 저장한 뒤 현재 정책으로 전환한다.
		doNothing().when(scope).require(CODE);
	}
	void excludeAgain() { doCallRealMethod().when(scope).require(CODE); clearInvocations(provider); }
	long jobId() { return jdbc.queryForObject("select id from weather_collection_job where station_code=? and observation_date=?",Long.class,CODE,DAY); }
	WeatherDailyRequests.Request today(long member) {
		requests.register(member,DAY,List.of(CODE));
		return requests.pending(member).stream().filter(r -> r.observationDate().equals(DAY)).findFirst().orElseThrow();
	}

	@Test void savedSuccessWithUnfinishedRoundIsRecoveredWithoutFetchingOrLosingLinks() {
		long member=actor.memberId(); var request=today(member);
		var source=collecting.collect(member,CODE,DAY,request.requestKey());
		long attempt=jdbc.queryForObject("select id from weather_collection_attempt where request_key=?",Long.class,request.requestKey());
		requests.defer(request.id(),"SAME_REQUEST_RUNNING","WEATHER_COLLECTION_IN_PROGRESS",jobId(),attempt);
		var original=jdbc.queryForMap("select * from weather_collection where id=?",source.id());
		excludeAgain(); var result=runner.resume();
		assertThat(result.succeeded()).isEqualTo(1);
		assertThat(jdbc.queryForMap("select state,last_error_code,last_job_id,last_attempt_id from weather_daily_request where id=?",request.id()))
			.containsEntry("state","SUCCEEDED").containsEntry("last_error_code",null).containsEntry("last_job_id",jobId()).containsEntry("last_attempt_id",attempt);
		assertThat(jdbc.queryForMap("select * from weather_collection where id=?",source.id())).isEqualTo(original);
		assertThat(runner.resume().succeeded()).isZero(); verifyNoInteractions(provider);
	}
	@Test void savedFailureKeepsItsActualErrorAndAttemptLink() {
		long member=actor.memberId(); var request=today(member);
		doThrow(WeatherException.unavailable()).when(provider).observations(CODE,DAY);
		assertThatThrownBy(() -> collecting.collect(member,CODE,DAY,request.requestKey())).isInstanceOf(WeatherException.class);
		long attempt=jdbc.queryForObject("select id from weather_collection_attempt where request_key=?",Long.class,request.requestKey());
		excludeAgain(); runner.resume();
		assertThat(jdbc.queryForMap("select state,last_error_code,last_job_id,last_attempt_id from weather_daily_request where id=?",request.id()))
			.containsEntry("state","FAILED").containsEntry("last_error_code","WEATHER_SERVICE_UNAVAILABLE").containsEntry("last_job_id",jobId()).containsEntry("last_attempt_id",attempt);
		verifyNoInteractions(provider);
	}
	@Test void runningRequestWaitsAndThenUsesThePersistedExpiryResultWithoutFetching() {
		long member=actor.memberId(); var request=today(member);
		var ticket=writer.collect(member,CODE,DAY,request.requestKey());
		excludeAgain(); assertThat(runner.resume().deferred()).isEqualTo(1);
		assertThat(jdbc.queryForObject("select state from weather_daily_request where id=?",String.class,request.id())).isEqualTo("WAITING");
		when(clock.instant()).thenReturn(Instant.parse("2026-11-27T08:46:00Z"));
		assertThat(runner.resume().failed()).isEqualTo(1);
		assertThat(jdbc.queryForMap("select state,last_error_code,last_attempt_id from weather_daily_request where id=?",request.id()))
			.containsEntry("state","FAILED").containsEntry("last_error_code","WEATHER_COLLECTION_RUN_EXPIRED").containsEntry("last_attempt_id",ticket.attemptId());
		verifyNoInteractions(provider);
	}
	@Test void retiredStationCanFilterBothHistoricalListsButCannotBeCollectedAgain() throws Exception {
		var admin=admin(); var source=collecting.collect(admin.id(),CODE,DAY,UUID.randomUUID().toString());
		excludeAgain();
		mvc.perform(get(JOBS).session(admin.session()).param("stationCode",CODE).param("date",DAY.toString()))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].stationCode").value(CODE)).andExpect(jsonPath("$.items[0].retryable").value(false));
		mvc.perform(get(SOURCES).session(admin.session()).param("stationCode",CODE).param("date",DAY.toString()))
			.andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(source.id()));
		mvc.perform(get(JOBS).session(admin.session()).param("stationCode","0000000000"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNSUPPORTED_WEATHER_STATION"));
		mvc.perform(post(SOURCES).session(admin.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"stationCode\":\""+CODE+"\",\"date\":\""+DAY+"\"}"))
			.andExpect(status().isBadRequest());
		verifyNoInteractions(provider);
	}
	@Test void completedRetryKeyReturnsTheSameSourceWhileANewKeyIsRejected() throws Exception {
		var admin=admin(); String first=UUID.randomUUID().toString(), retry=UUID.randomUUID().toString();
		doThrow(WeatherException.unavailable()).when(provider).observations(CODE,DAY);
		assertThatThrownBy(() -> collecting.collect(admin.id(),CODE,DAY,first)).isInstanceOf(WeatherException.class);
		long job=jobId(); doReturn(new RdaWeatherClient.Batch(List.of("<recovered/>"),1)).when(provider).observations(CODE,DAY);
		var source=collecting.retry(admin.id(),job,retry); excludeAgain();
		mvc.perform(post(JOBS+"/"+job+"/retry").session(admin.session()).with(csrf()).header("Idempotency-Key",retry))
			.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(source.id()));
		mvc.perform(post(JOBS+"/"+job+"/retry").session(admin.session()).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString()))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNSUPPORTED_WEATHER_STATION"));
		mvc.perform(post(JOBS+"/"+job+"/retry").session(admin.session()).with(csrf()).header("Idempotency-Key",first))
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WEATHER_IDEMPOTENCY_KEY_REUSED"));
		assertThat(jdbc.queryForObject("select count(*) from weather_collection_attempt",Integer.class)).isEqualTo(2);
		verifyNoInteractions(provider);
	}
	Account admin() throws Exception {
		String login="shinbuk-"+UUID.randomUUID();
		String response=mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"loginId\":\""+login+"\",\"name\":\"Historical station fixture\",\"password\":\"test-password\"}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		long id=((Number)JsonPath.read(response,"$.id")).longValue(); jdbc.update("update member set role='ADMIN' where id=?",id);
		var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, "test-password")))
			.andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
		return new Account(id,session);
	}
	record Account(long id, MockHttpSession session) {}
}
