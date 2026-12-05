package com.wonday.insurance.assessment;

import java.time.LocalDate;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

/* kwp6zgnrsh */
interface WeatherDailyRainfallRepository extends JpaRepository<WeatherDailyRainfall, Long> {

	Optional<WeatherDailyRainfall> findByStationIdAndObservationDateAndPayloadSha256AndNormalizationVersion(
		long stationId, LocalDate observationDate, String payloadSha256, String normalizationVersion);

	Optional<WeatherDailyRainfall> findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(
		long stationId, LocalDate observationDate, String normalizationVersion);
}