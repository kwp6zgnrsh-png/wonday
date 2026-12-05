package com.wonday.insurance.assessment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/* kwp6zgnrsh */
record WeatherAssessmentCancellationRequest(

	@NotBlank
	@Size(max = 500)
	String reason

) {
}