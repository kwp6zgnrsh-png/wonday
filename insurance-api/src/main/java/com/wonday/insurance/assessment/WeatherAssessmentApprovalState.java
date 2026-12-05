package com.wonday.insurance.assessment;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

/* kwp6zgnrsh */
record WeatherAssessmentApprovalState(
	Long jobId,
	String requestId,
	String status,
	@Nullable Long assessmentId,
	@Nullable TargetIndex targetIndex,
	@Nullable String resultFingerprint
) {
}