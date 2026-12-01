package com.wonday.insurance.weather;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 저장된 원본만 변환한다. 외부 기상 API 호출이나 관측값 보간은 하지 않는다. */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "insurance.weather.normalization.enabled", havingValue = "true", matchIfMissing = true)
class WeatherObservationWorker {
	private final WeatherNormalizationQueue queue;
	private final WeatherObservationNormalizer normalizer;
	@Scheduled(fixedDelayString = "${insurance.weather.normalization.delay-ms:60000}", initialDelayString = "${insurance.weather.normalization.delay-ms:60000}", scheduler = "weatherNormalizationTaskScheduler")
	public void run() {
		for (Long id : queue.due()) {
			WeatherNormalizationQueue.Ticket ticket=null;
			try {
				ticket=queue.claim(id);
				if (ticket!=null) normalizer.normalize(id);
			} catch (RuntimeException error) {
				String code=error instanceof WeatherException weather ? weather.getCode() : "WEATHER_OBSERVATION_STORAGE_UNAVAILABLE";
				try {if(ticket!=null)queue.failed(ticket,code);}
				catch (RuntimeException unavailable) {log.warn("Could not persist weather normalization retry: collection={}",id);}
				log.warn("Weather observation storage deferred: collection={}", id);
			}
		}
	}
}
