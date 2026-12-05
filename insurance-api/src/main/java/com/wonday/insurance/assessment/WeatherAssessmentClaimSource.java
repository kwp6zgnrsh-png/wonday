package com.wonday.insurance.assessment;

import java.time.LocalDateTime;

import org.jspecify.annotations.Nullable;

/* kwp6zgnrsh */
record WeatherAssessmentClaimSource(
	long claimCaseId,
	long contractId,
	long memberId,
	long assignmentId,
	long workEventId,
	String claimStatus,
	String eventType,
	String reasonCode,
	LocalDateTime eventOccurredAt,
	String workSnapshot,
	@Nullable String sourcePayload,
	@Nullable Long stationId,
	@Nullable String stationProvider,
	@Nullable String stationCode
) {
}