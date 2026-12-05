package com.wonday.insurance.assessment;

import java.util.Optional;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface WeatherDailyRainfallStationRepository extends Repository<WeatherDailyRainfallStation, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
		select station
		from WeatherDailyRainfallStation station
		where station.id = :stationId
		  and station.stationCode = :stationCode
		  and station.provider = 'RDA'
		  and station.enabled = true
		""")
	Optional<WeatherDailyRainfallStation> lockEnabledStation(@Param("stationId") long stationId,
		@Param("stationCode") String stationCode);
}