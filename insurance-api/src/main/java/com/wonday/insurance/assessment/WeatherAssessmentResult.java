package com.wonday.insurance.assessment;

import java.math.BigDecimal;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import tools.jackson.databind.JsonNode;

/* kwp6zgnrsh */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WeatherAssessmentResult(

	@JsonProperty("request_id")
	@Nullable
	String requestId,

	@JsonProperty("claim_case_id")
	@Nullable
	Long claimCaseId,

	@JsonProperty("target_index")
	@Nullable
	TargetIndex targetIndex,

	@Nullable
	BigDecimal score,

	@Nullable
	ResultStatus status,

	@Nullable
	String reason,

	@JsonProperty("component_scores")
	@Nullable
	JsonNode componentScores,

	@JsonProperty("data_quality")
	@Nullable
	JsonNode dataQuality,

	@JsonProperty("model_reference")
	@Nullable
	ModelReference modelReference

) {

	public enum TargetIndex {
		R1,
		R2
	}

	public enum ResultStatus {
		CALCULATED,
		PENDING,
		REJECTED,
		FAILED
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record ModelReference(

		@Nullable
		String algorithm,

		@JsonProperty("model_manifest_sha256")
		@Nullable
		String modelManifestSha256,

		@JsonProperty("weights_sha256")
		@Nullable
		String weightsSha256,

		@JsonProperty("threshold_reference_version")
		@Nullable
		String thresholdReferenceVersion,

		@JsonProperty("decision_policy_version")
		@Nullable
		String decisionPolicyVersion

	) {
	}

	@Override
	public String toString() {
		return "WeatherAssessmentResult[requestId=" + requestId
			+ ", claimCaseId=" + claimCaseId
			+ ", status=" + status + "]";
	}
}