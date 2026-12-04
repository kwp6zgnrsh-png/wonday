package com.wonday.insurance.weather;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 수집 허용 범위와 별개로 기존 카탈로그의 관측소 이력을 조회할 수 있다. */
@Component
@RequiredArgsConstructor
class WeatherStationHistory {
	private final GyeonggiStations scope;
	private final WeatherStationRepository stations;
	void requireKnown(String code) {
		if (code != null && code.matches("[0-9A-Z]{10}")
			&& (scope.names().containsKey(code) || stations.existsByProviderAndStationCode("RDA", code))) return;
		scope.require(code);
	}
}
