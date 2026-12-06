package com.wonday.insurance.weather;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.assessment.WeatherAssessmentRequestException;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WeatherDailyRainfallStore {

	private final WeatherDailyRainfallStationRepository stations;
	private final WeatherDailyRainfallRepository rainfalls;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public WeatherDailyRainfall save(long stationId, String stationCode, LocalDate observationDate,
		BigDecimal dailyRainMm, String payloadSha256, String payloadPagesJson) {
		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

		WeatherDailyRainfall candidate = WeatherDailyRainfall.collected(stationId, observationDate, dailyRainMm,
			payloadSha256, payloadPagesJson, nowUtc);

		stations.lockEnabledStation(stationId, stationCode)
			.orElseThrow(
				() -> new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "DAILY_RAINFALL_STATION_UNAVAILABLE",
					"일강수량을 저장할 활성 농진청 관측소를 확인할 수 없습니다."));

		Optional<WeatherDailyRainfall> existing = rainfalls.findByStationIdAndObservationDateAndPayloadSha256AndNormalizationVersion(
			stationId, observationDate, payloadSha256, WeatherDailyRainfall.NORMALIZATION_VERSION);

		if (existing.isPresent()) {
			WeatherDailyRainfall saved = existing.get();

			if (saved.getDailyRainMm().compareTo(candidate.getDailyRainMm()) != 0) {
				throw new IllegalStateException("같은 원본과 해석 버전의 일강수량이 서로 다릅니다.");
			}

			return saved;
		}

		return rainfalls.saveAndFlush(candidate);
	}
}