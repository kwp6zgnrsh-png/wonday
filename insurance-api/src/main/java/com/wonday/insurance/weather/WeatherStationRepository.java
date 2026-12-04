package com.wonday.insurance.weather;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface WeatherStationRepository extends JpaRepository<WeatherStation, Long> {
	boolean existsByProviderAndStationCode(String provider, String stationCode);
	List<WeatherStation> findByProviderAndEnabledTrueOrderByStationCode(String provider);
}
