package com.wonday.insurance.assessment;

/* kwp6zgnrsh */
public final class WeatherAssessmentMessaging {

	public static final String SCHEMA_VERSION = "weather-score.v1";

	public static final String REQUEST_TYPE = "weather.score.request.v1";
	public static final String RESULT_TYPE = "weather.score.result.v1";

	public static final String EXCHANGE = "wonday.weather.assessment";
	public static final String DEAD_LETTER_EXCHANGE = "wonday.weather.assessment.dlx";

	public static final String REQUEST_QUEUE = "wonday.weather.assessment.request.v1";
	public static final String RESULT_QUEUE = "wonday.weather.assessment.result.v1";

	public static final String REQUEST_ROUTING_KEY = "assessment.request.v1";
	public static final String RESULT_ROUTING_KEY = "assessment.result.v1";

	public static final String REQUEST_RETRY_5S_QUEUE = "wonday.weather.assessment.request.retry.5s.v1";
	public static final String REQUEST_RETRY_30S_QUEUE = "wonday.weather.assessment.request.retry.30s.v1";

	public static final String REQUEST_RETRY_5S_ROUTING_KEY = "assessment.request.retry.5s.v1";
	public static final String REQUEST_RETRY_30S_ROUTING_KEY = "assessment.request.retry.30s.v1";

	public static final String REQUEST_DEAD_QUEUE = "wonday.weather.assessment.request.dlq.v1";
	public static final String RESULT_DEAD_QUEUE = "wonday.weather.assessment.result.dlq.v1";

	public static final String REQUEST_DEAD_ROUTING_KEY = "request.dead.v1";
	public static final String RESULT_DEAD_ROUTING_KEY = "result.dead.v1";

	private WeatherAssessmentMessaging() {
	}
}