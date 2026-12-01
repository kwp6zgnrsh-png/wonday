package com.wonday.insurance.weather;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "insurance.weather.schedule.enabled", havingValue = "true", matchIfMissing = true)
class WeatherDailyScheduler {
	private final WeatherDailyCollection collecting;
	@Scheduled(cron = "0 30 17 * * *", zone = "GMT+9", scheduler = "weatherDailyTaskScheduler")
	public void collect() {
		try { collecting.run(); }
		catch (RuntimeException unavailable) { log.warn("Daily weather collection could not start; check database and batch actor configuration"); }
	}
	@Scheduled(fixedDelayString = "${insurance.weather.schedule.resume-delay-ms:60000}",
		initialDelayString = "${insurance.weather.schedule.resume-delay-ms:60000}", scheduler = "weatherDailyTaskScheduler")
	public void resume() {
		try { collecting.resume(); }
		catch (RuntimeException unavailable) { log.warn("Pending daily weather collection could not resume; requests remain stored"); }
	}
}
