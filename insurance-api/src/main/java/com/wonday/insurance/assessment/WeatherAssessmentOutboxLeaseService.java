package com.wonday.insurance.assessment;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/* kwp6zgnrsh */
@Service
@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
class WeatherAssessmentOutboxLeaseService {

	private static final int CANDIDATE_LIMIT = 20;

	private final WeatherAssessmentOutboxRepository events;
	private final Clock clock;
	private final long leaseSeconds;
	private final long retryBaseSeconds;
	private final long retryMaxSeconds;

	WeatherAssessmentOutboxLeaseService(WeatherAssessmentOutboxRepository events, Clock clock,
		@Value("${insurance.assessment.outbox.lease-seconds:60}") long leaseSeconds,
		@Value("${insurance.assessment.outbox.retry-base-seconds:5}") long retryBaseSeconds,
		@Value("${insurance.assessment.outbox.retry-max-seconds:300}") long retryMaxSeconds) {
		if (leaseSeconds < 1 || leaseSeconds > 3600) {
			throw new IllegalStateException("발행 작업 점유 기한은 1~3600초여야 합니다.");
		}

		if (retryBaseSeconds < 1 || retryMaxSeconds < retryBaseSeconds || retryMaxSeconds > 86400) {
			throw new IllegalStateException("재시도 간격은 1초 이상이며 최대 간격은 " + "기본 간격 이상·86400초 이하여야 합니다.");
		}

		this.events = events;
		this.clock = clock;
		this.leaseSeconds = leaseSeconds;
		this.retryBaseSeconds = retryBaseSeconds;
		this.retryMaxSeconds = retryMaxSeconds;
	}

	public Optional<ClaimedWeatherAssessmentOutbox> claimNext() {
		List<Long> candidates = events.findClaimableIds(WeatherAssessmentMessaging.REQUEST_TYPE, nowUtc(),
			PageRequest.of(0, CANDIDATE_LIMIT));

		for (Long eventId : candidates) {
			LocalDateTime now = nowUtc();
			LocalDateTime lockedUntil = now.plusSeconds(leaseSeconds);
			String lockToken = UUID.randomUUID().toString();

			int updated = events.tryClaim(eventId, WeatherAssessmentMessaging.REQUEST_TYPE, lockToken, now,
				lockedUntil);

			if (updated == 0) {
				// 후보 조회 이후 다른 작업자가 선점했다면 다음 후보를 확인한다.
				continue;
			}

			// 벌크 UPDATE가 영속성 컨텍스트를 비운 뒤 DB 상태를 다시 읽는다.
			WeatherAssessmentOutbox event = events.findById(eventId)
				.orElseThrow(() -> new IllegalStateException("선점한 이벤트를 찾을 수 없습니다."));

			if (!WeatherAssessmentOutbox.PROCESSING.equals(event.getPublishStatus()) || !lockToken.equals(
				event.getLockToken())) {
				throw new IllegalStateException("선점한 이벤트의 상태와 작업 토큰이 일치하지 않습니다.");
			}

			return Optional.of(ClaimedWeatherAssessmentOutbox.from(event));
		}

		return Optional.empty();
	}

	public boolean markPublished(ClaimedWeatherAssessmentOutbox claimed) {
		Objects.requireNonNull(claimed, "선점 결과가 필요합니다.");

		int updated = events.markPublished(claimed.eventId(), claimed.eventType(), claimed.lockToken(),
			resultTime(claimed));

		return updated == 1;
	}

	public boolean markRetryable(ClaimedWeatherAssessmentOutbox claimed, String errorCode) {
		Objects.requireNonNull(claimed, "선점 결과가 필요합니다.");

		if (errorCode == null || !errorCode.matches("[A-Z][A-Z0-9_]{0,63}")) {
			throw new IllegalArgumentException("오류 코드는 영문 대문자로 시작하는 " + "64자 이하의 대문자·숫자·밑줄이어야 합니다.");
		}

		LocalDateTime now = resultTime(claimed);
		long delaySeconds = retryDelaySeconds(claimed.attemptCount());

		int updated = events.markRetryable(claimed.eventId(), claimed.eventType(), claimed.lockToken(), now,
			now.plusSeconds(delaySeconds), errorCode);

		return updated == 1;
	}

	private long retryDelaySeconds(int attemptCount) {
		// 기본 설정: 5, 10, 20, 40, 80, 160, 300, 300...초
		int exponent = Math.min(attemptCount - 1, 30);
		long delay = retryBaseSeconds * (1L << exponent);

		return Math.min(delay, retryMaxSeconds);
	}

	private LocalDateTime resultTime(ClaimedWeatherAssessmentOutbox claimed) {
		LocalDateTime now = nowUtc();

		// 시스템 시계가 뒤로 조정돼도 생성 이전 시각을 저장하지 않는다.
		return now.isBefore(claimed.createdAt()) ? claimed.createdAt() : now;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}