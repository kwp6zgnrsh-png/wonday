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
		return new WeatherDailyCollection(stations, new WeatherProperties("https://unused.test", key), actor, collecting, clock, requests);
	}
	@Test void usesKoreanDateAndCollectsYesterdayAndTodayForAll24Stations() throws Exception {
		var runner = runner("configured-test-key"); var keys = new HashSet<String>();
		doAnswer(call -> {
			assertThat((LocalDate) call.getArgument(2)).isIn(LocalDate.of(2026,11,26), LocalDate.of(2026,11,27));
			assertThat(keys.add(call.getArgument(3))).isTrue(); return null;
		}).when(collecting).collect(eq(77L), anyString(), any(), anyString());
		var result = runner.run(); assertThat(result.runDate()).isEqualTo(LocalDate.of(2026,11,27)); assertThat(result.succeeded()).isEqualTo(48); assertThat(result.failed()).isZero();
		verify(collecting, times(48)).collect(eq(77L), anyString(), any(), anyString());
	}
	@Test void missingKeyNeverCreatesActorOrCallsProvider() throws Exception {
		var result = runner("").run(); assertThat(result.skipped()).isTrue(); verify(actor, never()).memberId(); verifyNoInteractions(collecting);
	}
	@Test void oneTargetFailureDoesNotStopOtherStationsOrDates() throws Exception {
		var runner = runner("configured"); doThrow(new WeatherException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"WEATHER_SERVICE_UNAVAILABLE","safe",1L,1L)).when(collecting).collect(eq(77L), eq("477802A001"), any(), anyString());
		var result = runner.run(); assertThat(result.failed()).isEqualTo(2); assertThat(result.succeeded()).isEqualTo(46);
	}
	@Test void distinguishesOtherRequestsFromTheSameBatchRequestAndKeepsBothPending() throws Exception {
		var runner=runner("configured");
		when(requests.pending(77L)).thenReturn(java.util.List.of(new WeatherDailyRequests.Request(1,LocalDate.of(2026,11,27),"477802A001",LocalDate.of(2026,11,26),"key")));
		for(Long attemptId:java.util.Arrays.asList(null,9L)) {
			doThrow(new WeatherException(org.springframework.http.HttpStatus.CONFLICT,"WEATHER_COLLECTION_IN_PROGRESS","safe",3L,attemptId))
				.when(collecting).collect(anyLong(),anyString(),any(),anyString());
			assertThat(runner.resume().deferred()).isEqualTo(1);
			verify(requests).defer(1,attemptId==null?"TARGET_BUSY":"SAME_REQUEST_RUNNING","WEATHER_COLLECTION_IN_PROGRESS",3L,attemptId);
		}
		verify(requests,never()).finish(anyLong(),anyBoolean(),any(),any(),any());
	}
	@Test void failedStartReleasesLocalOverlapGuard() throws Exception {
		var runner = runner("configured"); when(actor.memberId()).thenThrow(new IllegalStateException("private-db-detail")).thenReturn(77L);
		assertThatThrownBy(runner::run).isInstanceOf(IllegalStateException.class); assertThat(runner.run().succeeded()).isEqualTo(48);
	}
	@Test void deterministicKeysDistinguishTargetsAndNextDayRefresh() {
		var day=LocalDate.of(2026,11,27); String key=WeatherDailyCollection.requestKey(day,"477802A001",day);
		assertThat(key).isEqualTo(WeatherDailyCollection.requestKey(day,"477802A001",day));
		assertThat(key).isNotEqualTo(WeatherDailyCollection.requestKey(day.plusDays(1),"477802A001",day));
		assertThat(key).isNotEqualTo(WeatherDailyCollection.requestKey(day,"477802A001",day.minusDays(1)));
	}
	@Test void scheduledTimeIsFixedAndNotAnIntervalLoop() throws Exception {
		var scheduled=WeatherDailyScheduler.class.getDeclaredMethod("collect").getAnnotation(Scheduled.class);
		assertThat(scheduled.cron()).isEqualTo("0 30 17 * * *"); assertThat(scheduled.zone()).isEqualTo("GMT+9");
		assertThat(scheduled.scheduler()).isEqualTo("weatherDailyTaskScheduler");
	}
}
