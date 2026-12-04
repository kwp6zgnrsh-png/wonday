package com.wonday.wonbankapi.outbox.service;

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

import com.wonday.wonbankapi.outbox.dto.ClaimedOutboxEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent.Status;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;

@Service
@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
public class OutboxLeaseService {

	private static final List<Status> READY_STATUSES = List.of(Status.PENDING, Status.FAILED);

	private static final int CANDIDATE_LIMIT = 20;

	private final OutboxEventRepository events;
	private final Clock clock;
	private final long leaseSeconds;
	private final long retryBaseSeconds;
	private final long retryMaxSeconds;

	public OutboxLeaseService(OutboxEventRepository events, Clock clock,
		@Value("${wonbank.outbox.lease-seconds:60}") long leaseSeconds,
		@Value("${wonbank.outbox.retry-base-seconds:5}") long retryBaseSeconds,
		@Value("${wonbank.outbox.retry-max-seconds:300}") long retryMaxSeconds) {
		if (leaseSeconds < 1 || leaseSeconds > 3600) {
			throw new IllegalStateException("outbox 처리 기한은 1~3600초여야 합니다.");
		}

		if (retryBaseSeconds < 1 || retryMaxSeconds < retryBaseSeconds || retryMaxSeconds > 86400) {
			throw new IllegalStateException("outbox 재시도 간격은 1초 이상이며 " + "최대 간격은 기본 간격 이상·86400초 이하여야 합니다.");
		}

		this.events = events;
		this.clock = clock;
		this.leaseSeconds = leaseSeconds;
		this.retryBaseSeconds = retryBaseSeconds;
		this.retryMaxSeconds = retryMaxSeconds;
	}

	public Optional<ClaimedOutboxEvent> claimNext() {
		List<Long> candidates = events.findClaimableIds(READY_STATUSES, Status.PROCESSING, nowUtc(),
			PageRequest.of(0, CANDIDATE_LIMIT));

		for (Long eventId : candidates) {
			LocalDateTime now = nowUtc();
			LocalDateTime lockedUntil = now.plusSeconds(leaseSeconds);
			String lockToken = UUID.randomUUID().toString();

			int updated = events.tryClaim(eventId, READY_STATUSES, Status.PROCESSING, lockToken, now, lockedUntil);

			if (updated == 0) {
				// 후보 조회 후 다른 작업자가 먼저 선점한 경우다.
				continue;
			}

			// 벌크 UPDATE 후 DB에 반영된 상태를 새로 읽는다.
			OutboxEvent event = events.findById(eventId)
				.orElseThrow(() -> new IllegalStateException("선점한 outbox 이벤트를 찾을 수 없습니다."));

			if (event.getStatus() != Status.PROCESSING || !lockToken.equals(event.getLockToken())) {
				throw new IllegalStateException("선점한 outbox 이벤트의 작업 정보가 일치하지 않습니다.");
			}

			return Optional.of(ClaimedOutboxEvent.from(event));
		}

		return Optional.empty();
	}

	public boolean markPublished(ClaimedOutboxEvent claimed) {
		validateClaim(claimed);

		LocalDateTime now = resultTime(claimed);

		int updated = events.markPublished(claimed.eventId(), Status.PROCESSING, Status.PUBLISHED, claimed.lockToken(),
			now);

		return updated == 1;
	}

	public boolean markRetryable(ClaimedOutboxEvent claimed, String errorCode) {
		validateClaim(claimed);

		if (errorCode == null || !errorCode.matches("[A-Z][A-Z0-9_]{0,63}")) {
			throw new IllegalArgumentException("오류 코드는 영문 대문자로 시작하는 " + "64자 이하의 대문자·숫자·밑줄이어야 합니다.");
		}

		LocalDateTime now = resultTime(claimed);

		long retrySeconds = retryDelaySeconds(claimed.attemptCount());

		int updated = events.markRetryable(claimed.eventId(), Status.PROCESSING, Status.FAILED, claimed.lockToken(),
			now, now.plusSeconds(retrySeconds), errorCode);

		return updated == 1;
	}

	private long retryDelaySeconds(int attemptCount) {
		// 기본 설정: 5, 10, 20, 40, 80, 160, 300, 300...초.
		int exponent = Math.min(attemptCount - 1, 30);
		long delay = retryBaseSeconds * (1L << exponent);

		return Math.min(delay, retryMaxSeconds);
	}

	private LocalDateTime resultTime(ClaimedOutboxEvent claimed) {
		LocalDateTime now = nowUtc();

		// 시계가 뒤로 조정돼도 이벤트 발생 이전 시각을 기록하지 않는다.
		return now.isBefore(claimed.occurredAt()) ? claimed.occurredAt() : now;
	}

	private void validateClaim(ClaimedOutboxEvent claimed) {
		Objects.requireNonNull(claimed, "선점 결과가 필요합니다.");

		if (claimed.eventId() == null || claimed.eventId() <= 0) {
			throw new IllegalArgumentException("유효한 이벤트 ID가 필요합니다.");
		}

		if (claimed.lockToken() == null || claimed.lockToken().isBlank()) {
			throw new IllegalArgumentException("선점한 작업 토큰이 필요합니다.");
		}

		if (claimed.attemptCount() < 1) {
			throw new IllegalArgumentException("선점한 이벤트의 시도 횟수는 1 이상이어야 합니다.");
		}

		Objects.requireNonNull(claimed.occurredAt(), "이벤트 발생 시각이 필요합니다.");
		Objects.requireNonNull(claimed.lockedUntil(), "작업 만료 시각이 필요합니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}