package com.wonday.insurance.weather;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 저장된 원본만 변환한다. 외부 기상 API 호출이나 관측값 보간은 하지 않는다. */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "insurance.weather.normalization.enabled", havingValue = "true", matchIfMissing = true)
class WeatherObservationWorker {
	private final JdbcTemplate jdbc;
	private final WeatherObservationNormalizer normalizer;
	@Scheduled(fixedDelayString = "${insurance.weather.normalization.delay-ms:60000}", initialDelayString = "${insurance.weather.normalization.delay-ms:60000}")
	public void run() {
		// 최근 원본부터 제한된 개수만 처리한다. DB 장애는 상태가 없으므로 다음 회차에 재시도된다.
		var ids = jdbc.queryForList("""
			select c.id from weather_collection c where not exists
			(select 1 from weather_collection_normalization n where n.collection_id=c.id and n.normalization_version=?)
			order by c.id desc limit 20
			""", Long.class, WeatherObservationParser.VERSION);
		for (Long id : ids) {
			try { normalizer.normalize(id); }
			catch (RuntimeException error) { log.warn("Weather observation storage failed: collection={}", id); }
		}
	}
}
