package com.wonday.insurance.weather;

import com.wonday.insurance.member.WeatherBatchAccountService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
class WeatherDailyCollection {
	private final GyeonggiStations stations;
	private final WeatherProperties properties;
	private final WeatherBatchAccountService actor;
	private final WeatherCollectionService collecting;
	private final Clock clock;
	private final AtomicBoolean running = new AtomicBoolean();

	Result run() {
		LocalDate day = LocalDate.ofInstant(clock.instant(), ZoneId.of("GMT+9"));
		if (properties.serviceKey() == null || properties.serviceKey().isBlank() || !running.compareAndSet(false, true)) return new Result(day, 0, 0, true);
		try {
			long memberId = actor.memberId(); int succeeded = 0, failed = 0;
			// 전날 17:30 이후 자료도 확보해야 선행 강수 구간이 끊기지 않는다. 전날 전체와 당일 현재까지를 각각 읽는다.
			for (LocalDate target : List.of(day.minusDays(1), day)) {
				for (String code : stations.names().keySet()) {
					try {
						collecting.collect(memberId, code, target, requestKey(day, code, target)); succeeded++;
					} catch (RuntimeException error) {
						failed++;
						String reason = error instanceof WeatherException weather ? weather.getCode() : "WEATHER_COLLECTION_FAILED";
						log.warn("Daily weather collection failed: run={}, station={}, date={}, code={}", day, code, target, reason);
					}
				}
			}
			log.info("Daily weather collection completed: run={}, succeeded={}, failed={}", day, succeeded, failed);
			return new Result(day, succeeded, failed, false);
		} finally { running.set(false); }
	}
	static String requestKey(LocalDate runDate, String code, LocalDate date) {
		// 서버 재실행·다중 인스턴스도 동일 회차를 재전송한다. 전날 자료의 다음 날 갱신은 별도 회차다.
		return UUID.nameUUIDFromBytes(("weather-daily-v1|" + runDate + "|" + code + "|" + date).getBytes(StandardCharsets.UTF_8)).toString();
	}
	record Result(LocalDate runDate, int succeeded, int failed, boolean skipped) {}
}
