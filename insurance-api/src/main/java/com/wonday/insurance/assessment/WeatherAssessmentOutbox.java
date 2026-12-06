package com.wonday.insurance.assessment;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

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
@Table(name = "outbox_event")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WeatherAssessmentOutbox {

	static final String PENDING = "PENDING";
	static final String PROCESSING = "PROCESSING";
	static final String PUBLISHED = "PUBLISHED";
	static final String FAILED = "FAILED";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "event_ref", nullable = false, length = 36, columnDefinition = "char(36)")
	private String eventRef;

	@Column(name = "job_id", nullable = false)
	private long jobId;

	@Column(name = "event_type", nullable = false, length = 64)
	private String eventType;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "payload_json", nullable = false, columnDefinition = "json")
	private String payloadJson;

	@Column(name = "publish_status", nullable = false, length = 32)
	private String publishStatus;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "next_attempt_at", nullable = false)
	private LocalDateTime nextAttemptAt;

	@Nullable
	@Column(name = "lock_token", length = 36, columnDefinition = "char(36)")
	private String lockToken;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "locked_until")
	private LocalDateTime lockedUntil;

	@Nullable
	@Column(name = "last_error_code", length = 64)
	private String lastErrorCode;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "last_failed_at")
	private LocalDateTime lastFailedAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "published_at")
	private LocalDateTime publishedAt;

	static WeatherAssessmentOutbox pending(WeatherAssessmentJob job, LocalDateTime nowUtc) {
		Objects.requireNonNull(job, "계산 작업이 필요합니다.");

		Long jobId = job.getId();
		String requestId = job.getRequestId();
		String payload = job.getRequestPayloadJson();

		if (jobId == null || jobId <= 0) {
			throw new IllegalArgumentException("저장된 계산 작업에 대해서만 이벤트를 생성할 수 있습니다.");
		}

		if (!WeatherAssessmentJob.REQUESTED.equals(job.getStatus()) || job.hasResult()) {
			throw new IllegalStateException("요청 대기 중인 계산 작업만 발행할 수 있습니다.");
		}

		if (requestId == null || requestId.isBlank() || payload == null || payload.isBlank()) {
			throw new IllegalArgumentException("요청 ID와 요청 JSON이 있는 계산 작업이 필요합니다.");
		}

		LocalDateTime createdAt = Objects.requireNonNull(nowUtc, "이벤트 생성 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		if (createdAt.isBefore(job.getRequestedAt())) {
			createdAt = job.getRequestedAt();
		}

		WeatherAssessmentOutbox event = new WeatherAssessmentOutbox();

		event.eventRef = UUID.randomUUID().toString();
		event.jobId = jobId;
		event.eventType = WeatherAssessmentMessaging.REQUEST_TYPE;

		// 작업에 저장한 요청을 그대로 보관한다.
		event.payloadJson = payload;

		event.publishStatus = PENDING;
		event.attemptCount = 0;
		event.createdAt = createdAt;
		event.nextAttemptAt = createdAt;

		return event;
	}
}
