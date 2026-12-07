package com.wonday.insurance.support;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** {@link IntegrationTestSupport#clock} spy를 {@code Clock.fixed(instant, zone)}처럼 동작하게 만든다. */
public final class TestClocks {

	private TestClocks() {
	}

	public static void fix(Clock clock, Instant instant, ZoneId zone) {
		doReturn(instant).when(clock).instant();
		doReturn(zone).when(clock).getZone();
		doReturn(instant.toEpochMilli()).when(clock).millis();
		doAnswer(invocation -> Clock.fixed(instant, invocation.getArgument(0))).when(clock).withZone(any());
	}
}
