package com.wonday.insurance.assessment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.wonday.insurance.work.WorkGroupId;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/* kwp6zgnrsh */
public record WeatherAssessmentRequest(

	@JsonProperty("schema_version")
	@NotBlank
	@Pattern(regexp = "weather-score\\.v1")
	String schemaVersion,

	@JsonProperty("request_id")
	@NotBlank
	@Size(max = 200)
	String requestId,

	@JsonProperty("claim_case_id")
	@Positive
	long claimCaseId,

	@JsonProperty("station_code")
	@NotBlank
	@Size(max = 10)
	String stationCode,

	@JsonProperty("cancellation_reason")
	@NotNull
	CancellationReason cancellationReason,

	@NotNull
	@Valid
	Work work,

	@NotNull
	@Size(max = 1000)
	List<@NotNull @Valid Observation> observations,

	@JsonProperty("official_daily_rainfall")
	@NotNull
	List<@NotNull @Valid OfficialDailyRainfall> officialDailyRainfall

) {

	public WeatherAssessmentRequest {
		observations = List.copyOf(observations);
		officialDailyRainfall = List.copyOf(officialDailyRainfall);
	}

	public enum CancellationReason {
		RAIN,
		WIND,
		HEAT
	}

	public record Work(

		@JsonProperty("work_date")
		@NotNull
		LocalDate workDate,

		@JsonProperty("work_start")
		@NotBlank
		@Pattern(regexp = "08:00")
		String workStart,

		@JsonProperty("work_end")
		@NotBlank
		@Pattern(regexp = "17:00")
		String workEnd,

		@NotBlank
		@Pattern(regexp = "Asia/Seoul")
		String timezone,

		@JsonProperty("work_group_id")
		@NotNull
		WorkGroupId workGroupId

	) {
	}

	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Observation(

		@JsonProperty("date")
		@NotNull
		OffsetDateTime observedAt,

		@Nullable
		@DecimalMin("0")
		BigDecimal wind,

		@Nullable
		@DecimalMin("0")
		BigDecimal rn,

		@Nullable
		BigDecimal temp,

		@Nullable
		@DecimalMin("0")
		@DecimalMax("100")
		BigDecimal hum

	) {
	}

	public record OfficialDailyRainfall(

		@JsonProperty("station_code")
		@NotBlank
		@Size(max = 10)
		String stationCode,

		@JsonProperty("observation_date")
		@NotNull
		LocalDate observationDate,

		@JsonProperty("daily_rain_mm")
		@NotNull
		@DecimalMin("0")
		BigDecimal dailyRainMm,

		@JsonProperty("data_status")
		@NotBlank
		@Pattern(regexp = "VALID")
		String dataStatus

	) {
	}

	@Override
	public String toString() {
		return "WeatherAssessmentRequest[requestId=" + requestId
			+ ", claimCaseId=" + claimCaseId + "]";
	}
}