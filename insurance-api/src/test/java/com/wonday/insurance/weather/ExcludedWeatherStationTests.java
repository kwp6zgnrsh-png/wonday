package com.wonday.insurance.weather;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.member.WeatherBatchAccountService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExcludedWeatherStationTests {
	final Clock clock = Clock.fixed(Instant.parse("2026-12-04T08:30:00Z"), ZoneOffset.UTC);
	final MemberAccessService members = mock(MemberAccessService.class);
	final WeatherCollectionJobRepository jobs = mock(WeatherCollectionJobRepository.class);
	final WeatherCollectionAttemptRepository attempts = mock(WeatherCollectionAttemptRepository.class);

	@Test void oldExcludedJobCannotStartAnotherAttempt() throws Exception {
		var job = mock(WeatherCollectionJob.class);
		when(job.getStationCode()).thenReturn("487915A001");
		when(jobs.lockJob(10L)).thenReturn(Optional.of(job));
		var writer = new WeatherCollectionJobWriter(members, new GyeonggiStations(), jobs, attempts,
			mock(WeatherCollectionWriter.class), mock(WeatherCollectionRepository.class),
			mock(EntityManager.class), clock, new WeatherProperties("https://unused.test", "test-only"));
		assertThatThrownBy(() -> writer.retry(77L, 10L, UUID.randomUUID().toString()))
			.isInstanceOfSatisfying(WeatherException.class,
				error -> assertThat(error.getCode()).isEqualTo("UNSUPPORTED_WEATHER_STATION"));
		verifyNoInteractions(attempts);
		verify(job, never()).start(any(), any());
	}

	@Test void oldExcludedJobRemainsVisibleButIsNotRetryable() throws Exception {
		var job = mock(WeatherCollectionJob.class);
		when(job.getId()).thenReturn(10L);
		when(job.getStationCode()).thenReturn("487915A001");
		when(job.getState()).thenReturn(WeatherCollectionJob.State.FAILED);
		when(job.retryable(any())).thenReturn(true);
		when(jobs.findById(10L)).thenReturn(Optional.of(job));
		var service = new WeatherCollectionJobService(members, jobs, attempts, new GyeonggiStations(), clock,
			mock(WeatherBatchAccountService.class));
		var result = service.detail(77L, 10L);
		assertThat(result.stationCode()).isEqualTo("487915A001");
		assertThat(result.state()).isEqualTo(WeatherCollectionJob.State.FAILED);
		assertThat(result.retryable()).isFalse();
	}
}
