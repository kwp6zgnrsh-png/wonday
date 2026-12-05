package com.wonday.insurance.assessment;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "weather_collection_normalization")
@IdClass(WeatherAssessmentNormalizationId.class)
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WeatherAssessmentNormalization {

	@Id
	@Column(name = "collection_id", nullable = false)
	private Long collectionId;

	@Id
	@Column(name = "normalization_version", nullable = false, length = 32)
	private String normalizationVersion;

	@Column(nullable = false, length = 16)
	private String state;

	@Column(name = "row_count", nullable = false)
	private int rowCount;
}