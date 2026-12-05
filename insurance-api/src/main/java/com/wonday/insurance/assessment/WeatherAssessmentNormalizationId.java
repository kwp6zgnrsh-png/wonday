package com.wonday.insurance.assessment;

import java.io.Serial;
import java.io.Serializable;

import lombok.Data;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Data
@NoArgsConstructor
public class WeatherAssessmentNormalizationId implements Serializable {

	@Serial
	private static final long serialVersionUID = 1L;

	private Long collectionId;
	private String normalizationVersion;
}