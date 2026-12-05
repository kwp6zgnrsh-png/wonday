package com.wonday.insurance.assessment;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/* kwp6zgnrsh */
record ClaimedWeatherAssessmentOutbox(Long eventId, String eventRef, Long jobId, String eventType, String payloadJson,
									  String lockToken, int attemptCount, LocalDateTime createdAt,
									  LocalDateTime lockedUntil) {

	ClaimedWeatherAssessmentOutbox {
		if (eventId == null || eventId <= 0) {
			throw new IllegalArgumentException("유효한 이벤트 ID가 필요합니다.");
		}

		if (jobId == null || jobId <= 0) {
			throw new IllegalArgumentException("유효한 계산 작업 ID가 필요합니다.");
		}

		requireUuid(eventRef);
		requireUuid(lockToken);

		if (!WeatherAssessmentMessaging.REQUEST_TYPE.equals(eventType)) {
			throw new IllegalArgumentException("지원하지 않는 이벤트 유형입니다.");
		}

		if (payloadJson == null || payloadJson.isBlank()) {
			throw new IllegalArgumentException("발행할 요청 JSON이 필요합니다.");
		}

		if (attemptCount <= 0) {
			throw new IllegalArgumentException("선점 횟수는 양수여야 합니다.");
		}

		Objects.requireNonNull(createdAt, "이벤트 생성 시각이 필요합니다.");
		Objects.requireNonNull(lockedUntil, "작업 점유 만료 시각이 필요합니다.");

		if (!lockedUntil.isAfter(createdAt)) {
			throw new IllegalArgumentException("작업 점유 만료 시각은 이벤트 생성 시각보다 뒤여야 합니다.");
		}
	}

	static ClaimedWeatherAssessmentOutbox from(WeatherAssessmentOutbox event) {
		Objects.requireNonNull(event, "선점한 이벤트가 필요합니다.");

		if (!WeatherAssessmentOutbox.PROCESSING.equals(event.getPublishStatus())) {
			throw new IllegalStateException("처리 중인 이벤트만 선점 결과로 반환할 수 있습니다.");
		}

		return new ClaimedWeatherAssessmentOutbox(event.getId(), event.getEventRef(), event.getJobId(),
			event.getEventType(), event.getPayloadJson(), event.getLockToken(), event.getAttemptCount(),
			event.getCreatedAt(), event.getLockedUntil());
	}

	private static void requireUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("UUID가 필요합니다.");
		}

		String normalized;

		try {
			normalized = UUID.fromString(value).toString();
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("유효한 UUID 형식이 아닙니다.", exception);
		}

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("표준 UUID 형식이어야 합니다.");
		}
	}

	@Override
	public String toString() {
		return "ClaimedWeatherAssessmentOutbox[eventId=" + eventId + ", jobId=" + jobId + ", attemptCount="
			+ attemptCount + "]";
	}
}