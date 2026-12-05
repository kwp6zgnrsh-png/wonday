package com.wonday.insurance.assessment;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "risk_assessment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WeatherRiskAssessment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "claim_case_id", nullable = false)
	private long claimCaseId;

	@Column(name = "revision_no", nullable = false)
	private int revisionNo;

	@Column(name = "work_event_id", nullable = false)
	private long workEventId;

	@Column(name = "station_id", nullable = false)
	private long stationId;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "window_start_at", nullable = false)
	private LocalDateTime windowStartAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "window_end_at", nullable = false)
	private LocalDateTime windowEndAt;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(
		name = "weather_features_json",
		nullable = false,
		columnDefinition = "json"
	)
	private String weatherFeaturesJson;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(
		name = "data_quality_json",
		nullable = false,
		columnDefinition = "json"
	)
	private String dataQualityJson;

	@Column(name = "rule_version", nullable = false, length = 64)
	private String ruleVersion;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(
		name = "index_results_json",
		nullable = false,
		columnDefinition = "json"
	)
	private String indexResultsJson;

	@Nullable
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "applied_rates_json", columnDefinition = "json")
	private String appliedRatesJson;

	@Nullable
	@Column(name = "calculated_amount")
	private Long calculatedAmount;

	@Column(
		name = "decision_reason",
		nullable = false,
		columnDefinition = "text"
	)
	private String decisionReason;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "calculated_at", nullable = false)
	private LocalDateTime calculatedAt;

	static WeatherRiskAssessment calculated(
		long claimCaseId,
		int revisionNo,
		long workEventId,
		long stationId,
		LocalDateTime windowStartAt,
		LocalDateTime windowEndAt,
		String weatherFeaturesJson,
		String dataQualityJson,
		String ruleVersion,
		String indexResultsJson,
		LocalDateTime calculatedAtUtc
	) {
		if (claimCaseId <= 0
			|| revisionNo <= 0
			|| workEventId <= 0
			|| stationId <= 0) {

			throw new IllegalArgumentException(
				"청구·평가 차수·근로 이벤트·관측소 식별값은 양수여야 합니다."
			);
		}

		LocalDateTime start = Objects.requireNonNull(
			windowStartAt,
			"관측 시작 시각이 필요합니다."
		).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime end = Objects.requireNonNull(
			windowEndAt,
			"관측 종료 시각이 필요합니다."
		).truncatedTo(ChronoUnit.MICROS);

		if (!end.isAfter(start)) {
			throw new IllegalArgumentException(
				"관측 종료 시각은 시작 시각보다 늦어야 합니다."
			);
		}

		requireJson(weatherFeaturesJson, "계산 입력");
		requireJson(dataQualityJson, "관측 품질");
		requireJson(indexResultsJson, "계산 결과");

		if (ruleVersion == null
			|| ruleVersion.isBlank()
			|| ruleVersion.length() > 64) {

			throw new IllegalArgumentException(
				"계산 기준 버전은 1~64자여야 합니다."
			);
		}

		WeatherRiskAssessment assessment =
			new WeatherRiskAssessment();

		assessment.claimCaseId = claimCaseId;
		assessment.revisionNo = revisionNo;
		assessment.workEventId = workEventId;
		assessment.stationId = stationId;
		assessment.windowStartAt = start;
		assessment.windowEndAt = end;
		assessment.weatherFeaturesJson = weatherFeaturesJson;
		assessment.dataQualityJson = dataQualityJson;
		assessment.ruleVersion = ruleVersion;
		assessment.indexResultsJson = indexResultsJson;

		// 워커는 점수만 계산한다. 지급 금액은 승인 단계에서 결정한다.
		assessment.appliedRatesJson = null;
		assessment.calculatedAmount = null;
		assessment.decisionReason =
			"SCORE_CALCULATED_AWAITING_APPROVAL";

		assessment.calculatedAt = Objects.requireNonNull(
			calculatedAtUtc,
			"계산 결과 저장 시각이 필요합니다."
		).truncatedTo(ChronoUnit.MICROS);

		return assessment;
	}

	private static void requireJson(
		String value,
		String description
	) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(
				description + " JSON이 필요합니다."
			);
		}
	}
}