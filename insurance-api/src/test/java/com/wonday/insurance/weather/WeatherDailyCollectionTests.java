package com.wonday.insurance.weather;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.wonday.insurance.member.WeatherBatchAccountService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

class WeatherDailyCollectionTests {
	final Clock clock = Clock.fixed(Instant.parse("2026-11-26T15:00:01Z"), ZoneOffset.UTC);
	final WeatherBatchAccountService actor = mock(WeatherBatchAccountService.class);
	final WeatherCollectionService collecting = mock(WeatherCollectionService.class);
	final WeatherDailyRequests requests = mock(WeatherDailyRequests.class);
	WeatherDailyCollection runner(String key) throws Exception {
		when(actor.memberId()).thenReturn(77L);
		var stations=new GyeonggiStations();var day=LocalDate.of(2026,11,27);
		var rows=new java.util.ArrayList<WeatherDailyRequests.Request>();
		for(var date:java.util.List.of(day.minusDays(1),day))for(var code:stations.names().keySet())
			rows.add(new WeatherDailyRequests.Request(rows.size()+1,day,code,date,WeatherDailyCollection.requestKey(day,code,date)));
		when(requests.pending(77L)).thenReturn(rows);
		when(collecting.collect(anyLong(),anyString(),any(),anyString())).thenReturn(new WeatherCollectionView(1,"station",day,"RECEIVED",1,"hash",null));
		return new WeatherDailyCollection(stations, new WeatherProperties("https://unused.test", key), actor, collecting, clock, requests);
	}
	@Test void usesKoreanDateAndCollectsYesterdayAndTodayForAll23Stations() throws Exception {
		var runner = runner("configured-test-key"); var keys = new HashSet<String>();
		doAnswer(call -> {
			assertThat((String) call.getArgument(1)).isNotEqualTo("487915A001");
			assertThat((LocalDate) call.getArgument(2)).isIn(LocalDate.of(2026,11,26), LocalDate.of(2026,11,27));
			assertThat(keys.add(call.getArgument(3))).isTrue(); return new WeatherCollectionView(1,"station",call.getArgument(2),"RECEIVED",1,"hash",null);
		}).when(collecting).collect(eq(77L), anyString(), any(), anyString());
		var result = runner.run(); assertThat(result.runDate()).isEqualTo(LocalDate.of(2026,11,27)); assertThat(result.succeeded()).isEqualTo(46); assertThat(result.failed()).isZero();
		verify(collecting, times(46)).collect(eq(77L), anyString(), any(), anyString());
	}
	@Test void missingKeyNeverCreatesActorOrCallsProvider() throws Exception {
		var result = runner("").run(); assertThat(result.skipped()).isTrue(); verify(actor, never()).memberId(); verifyNoInteractions(collecting);
	}
	@Test void oneTargetFailureDoesNotStopOtherStationsOrDates() throws Exception {
		var runner = runner("configured"); doThrow(new WeatherException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"WEATHER_SERVICE_UNAVAILABLE","safe",1L,1L)).when(collecting).collect(eq(77L), eq("477802A001"), any(), anyString());
		var result = runner.run(); assertThat(result.failed()).isEqualTo(2); assertThat(result.succeeded()).isEqualTo(44);
	}
	@Test void distinguishesOtherRequestsFromTheSameBatchRequestAndKeepsBothPending() throws Exception {
		var runner=runner("configured");
		when(requests.pending(77L)).thenReturn(java.util.List.of(new WeatherDailyRequests.Request(1,LocalDate.of(2026,11,27),"477802A001",LocalDate.of(2026,11,26),"key")));
		for(Long attemptId:java.util.Arrays.asList(null,9L)) {
			doThrow(new WeatherException(org.springframework.http.HttpStatus.CONFLICT,"WEATHER_COLLECTION_IN_PROGRESS","safe",3L,attemptId))
				.when(collecting).collect(anyLong(),anyString(),any(),anyString());
			assertThat(runner.resume().deferred()).isEqualTo(1);
			verify(requests).deferRequest(argThat(r->r.id()==1),eq(attemptId==null?"TARGET_BUSY":"SAME_REQUEST_RUNNING"),eq("WEATHER_COLLECTION_IN_PROGRESS"),eq(3L),eq(attemptId));
		}
		verify(requests,never()).finish(anyLong(),anyBoolean(),any(),any(),any());
	}
	@Test void failedStartReleasesLocalOverlapGuard() throws Exception {
		var runner = runner("configured"); when(actor.memberId()).thenThrow(new IllegalStateException("private-db-detail")).thenReturn(77L);
		assertThatThrownBy(runner::run).isInstanceOf(IllegalStateException.class); assertThat(runner.run().succeeded()).isEqualTo(46);
	}
	@Test void excludedStationPendingBeforeDeploymentIsFinishedWithoutCollection() throws Exception {
		var runner = runner("configured"); var day = LocalDate.of(2026,11,27);
		when(requests.pending(77L)).thenReturn(java.util.List.of(
			new WeatherDailyRequests.Request(101,day,"487915A001",day.minusDays(1),"old-shinbuk"),
			new WeatherDailyRequests.Request(102,day,"477802A001",day,"supported")));
		when(requests.resolveExcluded(eq(77L), any())).thenReturn(WeatherCollectionJob.State.FAILED);
		var result = runner.resume();
		assertThat(result.failed()).isEqualTo(1); assertThat(result.succeeded()).isEqualTo(1); assertThat(result.deferred()).isZero();
		verify(requests).resolveExcluded(eq(77L), argThat(request -> request.id() == 101));
		verify(collecting,never()).collect(anyLong(),eq("487915A001"),any(),anyString());
		verify(collecting).collect(77L,"477802A001",day,"supported");
	}
	@Test void excludedRequestsCountStoredSuccessAndStillRunningWithoutCollection() throws Exception {
		var runner = runner("configured"); var day = LocalDate.of(2026,11,27);
		when(requests.pending(77L)).thenReturn(java.util.List.of(
			new WeatherDailyRequests.Request(101,day,"487915A001",day.minusDays(1),"completed"),
			new WeatherDailyRequests.Request(102,day,"487915A001",day,"running")));
		when(requests.resolveExcluded(eq(77L),any())).thenReturn(WeatherCollectionJob.State.SUCCEEDED,WeatherCollectionJob.State.RUNNING);
		var result=runner.resume();
		assertThat(result.succeeded()).isEqualTo(1); assertThat(result.deferred()).isEqualTo(1); assertThat(result.failed()).isZero();
		verifyNoInteractions(collecting);
	}
	@Test void deterministicKeysDistinguishTargetsAndNextDayRefresh() {
		var day=LocalDate.of(2026,11,27); String key=WeatherDailyCollection.requestKey(day,"477802A001",day);
		assertThat(key).isEqualTo(WeatherDailyCollection.requestKey(day,"477802A001",day));
		assertThat(key).isNotEqualTo(WeatherDailyCollection.requestKey(day.plusDays(1),"477802A001",day));
		assertThat(key).isNotEqualTo(WeatherDailyCollection.requestKey(day,"477802A001",day.minusDays(1)));
		String scheduled=WeatherDailyCollection.scheduledRequestKey(day,"477802A001",day);
		assertThat(scheduled).isEqualTo(WeatherDailyCollection.scheduledRequestKey(day,"477802A001",day));
		assertThat(scheduled).isNotEqualTo(key);
	}
	@Test void scheduledTimeIsFixedAndNotAnIntervalLoop() throws Exception {
		var scheduled=WeatherDailyScheduler.class.getDeclaredMethod("collect").getAnnotation(Scheduled.class);
		assertThat(scheduled.cron()).isEqualTo("0 30 17 * * *"); assertThat(scheduled.zone()).isEqualTo("GMT+9");
		assertThat(scheduled.scheduler()).isEqualTo("weatherDailyTaskScheduler");
	}
}
