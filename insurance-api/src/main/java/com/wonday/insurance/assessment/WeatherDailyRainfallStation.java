package com.wonday.insurance.assessment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "weather_station")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WeatherDailyRainfallStation {

	@Id
	private Long id;

	@Column(nullable = false, length = 64)
	private String provider;

	@Column(name = "station_code", nullable = false, length = 40)
	private String stationCode;

	@Column(nullable = false)
	private boolean enabled;
}