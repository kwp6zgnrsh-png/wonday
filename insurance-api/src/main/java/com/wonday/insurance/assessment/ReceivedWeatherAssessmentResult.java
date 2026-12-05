package com.wonday.insurance.assessment;

import tools.jackson.databind.JsonNode;

/* kwp6zgnrsh */
record ReceivedWeatherAssessmentResult(
	WeatherAssessmentResult result,
	JsonNode body,
	String payload,
	String fingerprint
) {

	@Override
	public String toString() {
		return "ReceivedWeatherAssessmentResult[requestId="
			+ result.requestId()
			+ ", status=" + result.status() + "]";
	}
}