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
	WeatherDailyCollection runner(String key) throws Exception {
		when(actor.memberId()).thenReturn(77L);
		return new WeatherDailyCollection(new GyeonggiStations(), new WeatherProperties("https://unused.test", key), actor, collecting, clock);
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
		var runner = runner("configured"); doThrow(WeatherException.unavailable()).when(collecting).collect(eq(77L), eq("477802A001"), any(), anyString());
		var result = runner.run(); assertThat(result.failed()).isEqualTo(2); assertThat(result.succeeded()).isEqualTo(46);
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
