package com.wonday.insurance.assessment;

import java.time.OffsetDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

/* kwp6zgnrsh */
public record WeatherAssessmentJobResponse(
	long jobId,
	String requestId,
	long claimCaseId,
	TargetIndex targetIndex,
	String status,
	@Nullable Long assessmentId,
	@Nullable String errorCode,
	OffsetDateTime requestedAt,
	@Nullable OffsetDateTime completedAt
) {

	static WeatherAssessmentJobResponse from(
		WeatherAssessmentJob job
	) {
		return new WeatherAssessmentJobResponse(
			Objects.requireNonNull(job.getId()),
			Objects.requireNonNull(job.getRequestId()),
			job.getClaimCaseId(),
			Objects.requireNonNull(job.getTargetIndex()),
			job.getStatus(),
			job.getAssessmentId(),
			job.getErrorCode(),
			Objects.requireNonNull(
				ApiTime.fromUtc(job.getRequestedAt())),
			ApiTime.fromUtc(job.getCompletedAt())
		);
	}
}