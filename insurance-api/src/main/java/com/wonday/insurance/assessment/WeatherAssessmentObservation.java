package com.wonday.insurance.assessment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "weather_observation")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WeatherAssessmentObservation {

	@Id
	private Long id;

	@Column(name = "station_id", nullable = false)
	private long stationId;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "observed_at", nullable = false)
	private LocalDateTime observedAt;

	@Nullable
	@Column(name = "temperature_c", precision = 6, scale = 2)
	private BigDecimal temperature;

	@Nullable
	@Column(name = "humidity_pct", precision = 5, scale = 2)
	private BigDecimal humidity;

	@Nullable
	@Column(name = "wind_speed_ms", precision = 6, scale = 2)
	private BigDecimal wind;

	@Nullable
	@Column(name = "rainfall_mm", precision = 8, scale = 2)
	private BigDecimal rainfall;

	@Nullable
	@Column(name = "source_collection_id")
	private Long sourceCollectionId;

	@Nullable
	@Column(name = "source_observation_date")
	private LocalDate sourceObservationDate;

	@Nullable
	@Column(name = "source_observed_at", length = 32)
	private String sourceObservedAt;

	@Column(name = "normalization_version", nullable = false, length = 32)
	private String normalizationVersion;
}