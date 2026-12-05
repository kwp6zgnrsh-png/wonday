package com.wonday.insurance.assessment;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "ai_analysis_job")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WeatherAssessmentJob {

	static final String REQUESTED = "REQUESTED";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "claim_case_id", nullable = false)
	private long claimCaseId;

	@Nullable
	@Column(name = "request_id", length = 200)
	private String requestId;

	@Nullable
	@Column(name = "assessment_id")
	private Long assessmentId;

	@Column(name = "model_version", nullable = false, length = 64)
	private String modelVersion;

	@Nullable
	@Enumerated(EnumType.STRING)
	@Column(name = "target_index", length = 2)
	private TargetIndex targetIndex;

	@Column(nullable = false, length = 32)
	private String status;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Nullable
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "request_payload_json", columnDefinition = "json")
	private String requestPayloadJson;

	@Nullable
	@Column(
		name = "request_fingerprint",
		length = 64,
		columnDefinition = "char(64)"
	)
	private String requestFingerprint;

	@Nullable
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "result_payload_json", columnDefinition = "json")
	private String resultPayloadJson;

	@Nullable
	@Column(
		name = "result_fingerprint",
		length = 64,
		columnDefinition = "char(64)"
	)
	private String resultFingerprint;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "requested_at", nullable = false)
	private LocalDateTime requestedAt;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "result_received_at")
	private LocalDateTime resultReceivedAt;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "completed_at")
	private LocalDateTime completedAt;

	@Nullable
	@Column(name = "error_code", length = 64)
	private String errorCode;

	static WeatherAssessmentJob requested(
		long claimCaseId,
		String requestId,
		String modelVersion,
		TargetIndex targetIndex,
		String requestPayloadJson,
		String requestFingerprint,
		LocalDateTime nowUtc
	) {
		if (claimCaseId <= 0) {
			throw new IllegalArgumentException("유효한 청구 ID가 필요합니다.");
		}

		if (requestId == null
			|| !requestId.matches("[\\x21-\\x7E]{1,200}")) {
			throw new IllegalArgumentException(
				"요청 ID는 공백 없는 ASCII 문자 1~200자여야 합니다.");
		}

		if (modelVersion == null
			|| modelVersion.isBlank()
			|| modelVersion.length() > 64) {
			throw new IllegalArgumentException(
				"모델 버전은 1~64자여야 합니다.");
		}

		requirePayload(requestPayloadJson, "요청");
		requireFingerprint(requestFingerprint);

		WeatherAssessmentJob job = new WeatherAssessmentJob();

		job.claimCaseId = claimCaseId;
		job.requestId = requestId;
		job.modelVersion = modelVersion;
		job.targetIndex = Objects.requireNonNull(
			targetIndex, "계산 대상 지수가 필요합니다.");
		job.requestPayloadJson = requestPayloadJson;
		job.requestFingerprint = requestFingerprint;
		job.status = REQUESTED;
		job.attemptCount = 0;
		job.requestedAt = Objects.requireNonNull(
				nowUtc, "요청 시각이 필요합니다.")
			.truncatedTo(ChronoUnit.MICROS);

		return job;
	}

	boolean hasResult() {
		return resultFingerprint != null;
	}

	void complete(
		ResultStatus resultStatus,
		@Nullable Long assessmentId,
		String resultPayloadJson,
		String resultFingerprint,
		@Nullable String errorCode,
		LocalDateTime nowUtc
	) {
		if (requestId == null || !REQUESTED.equals(status)) {
			throw new IllegalStateException(
				"결과를 반영할 수 있는 계산 요청이 아닙니다.");
		}

		if (hasResult()) {
			throw new IllegalStateException(
				"이미 결과가 반영된 계산 요청입니다.");
		}

		Objects.requireNonNull(resultStatus, "계산 결과 상태가 필요합니다.");
		requirePayload(resultPayloadJson, "결과");
		requireFingerprint(resultFingerprint);

		if (resultStatus == ResultStatus.CALCULATED) {
			if (assessmentId == null || assessmentId <= 0) {
				throw new IllegalArgumentException(
					"계산 완료 결과에는 저장된 평가 ID가 필요합니다.");
			}

			if (errorCode != null) {
				throw new IllegalArgumentException(
					"계산 완료 결과에는 오류 코드를 저장하지 않습니다.");
			}
		} else {
			if (assessmentId != null) {
				throw new IllegalArgumentException(
					"미계산 결과에는 평가 ID를 연결하지 않습니다.");
			}

			if (errorCode == null
				|| !errorCode.matches("[A-Z][A-Z0-9_]{0,63}")) {
				throw new IllegalArgumentException(
					"보류·거절·실패 결과에는 유효한 사유 코드가 필요합니다.");
			}
		}

		LocalDateTime receivedAt = Objects.requireNonNull(
				nowUtc, "결과 수신 시각이 필요합니다.")
			.truncatedTo(ChronoUnit.MICROS);

		// 시스템 시계가 뒤로 조정돼도 요청 이전 시각을 저장하지 않는다.
		if (receivedAt.isBefore(requestedAt)) {
			receivedAt = requestedAt;
		}

		this.assessmentId = assessmentId;
		this.resultPayloadJson = resultPayloadJson;
		this.resultFingerprint = resultFingerprint;
		this.resultReceivedAt = receivedAt;
		this.completedAt = receivedAt;
		this.errorCode = errorCode;
		this.status = resultStatus.name();
	}

	private static void requirePayload(
		String payload,
		String description
	) {
		if (payload == null || payload.isBlank()) {
			throw new IllegalArgumentException(
				description + " JSON 원본이 필요합니다.");
		}
	}

	private static void requireFingerprint(String fingerprint) {
		if (fingerprint == null
			|| !fingerprint.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException(
				"SHA-256 지문은 소문자 16진수 64자리여야 합니다.");
		}
	}
}