package com.wonday.insurance.assessment;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.assessment.WeatherAssessmentRequest.CancellationReason;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;
import com.wonday.insurance.member.MemberAccessService;

/* kwp6zgnrsh */
@Service
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentRequestService {

	private final MemberAccessService members;
	private final WeatherAssessmentClaimReader claimReader;
	private final WeatherAssessmentRequestFactory requestFactory;
	private final WeatherAssessmentJobRepository jobs;
	private final WeatherAssessmentOutboxRepository events;
	private final WeatherAssessmentJson json;
	private final Clock clock;
	private final String modelVersion;

	WeatherAssessmentRequestService(MemberAccessService members, WeatherAssessmentClaimReader claimReader,
		WeatherAssessmentRequestFactory requestFactory, WeatherAssessmentJobRepository jobs,
		WeatherAssessmentOutboxRepository events, WeatherAssessmentJson json, Clock clock,
		@Value("${insurance.assessment.model-version:FrozenECOD_training_frozen_v1}") String modelVersion) {
		if (modelVersion == null || modelVersion.isBlank() || modelVersion.length() > 64) {
			throw new IllegalStateException("모델 버전은 1~64자여야 합니다.");
		}

		this.members = members;
		this.claimReader = claimReader;
		this.requestFactory = requestFactory;
		this.jobs = jobs;
		this.events = events;
		this.json = json;
		this.clock = clock;
		this.modelVersion = modelVersion;
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Creation create(long adminId, long claimCaseId, String requestId) {
		return createInternal(adminId, claimCaseId, requestId, null);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Creation createPrepared(long adminId, long claimCaseId, String requestId, String expectedSourceFingerprint) {
		if (expectedSourceFingerprint == null || !expectedSourceFingerprint.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("준비 단계에서 계산한 청구 원본 지문이 필요합니다.");
		}

		return createInternal(adminId, claimCaseId, requestId, expectedSourceFingerprint);
	}

	private Creation createInternal(long adminId, long claimCaseId, String requestId,
		@Nullable String expectedSourceFingerprint) {
		// 준비 단계 이후 관리자 권한이 변경됐을 수도 있다.
		members.lockAdmin(adminId);

		if (claimCaseId <= 0) {
			throw new WeatherAssessmentRequestException(HttpStatus.BAD_REQUEST, "INVALID_CLAIM_ID", "청구 ID는 양수여야 합니다.");
		}

		String normalizedRequestId = WeatherAssessmentRequestFactory.normalizeRequestId(requestId);

		Optional<WeatherAssessmentJob> existing = jobs.findByRequestId(normalizedRequestId);

		if (existing.isPresent()) {
			return replay(existing.get(), claimCaseId);
		}

		// 청구 잠금 획득 후 현재 DB 값을 다시 읽는다.
		WeatherAssessmentClaimSource source = claimReader.lockAndRead(claimCaseId);

		// 외부 조회나 청구 잠금 대기 중 동일 요청이 생성됐을 수 있다.
		existing = jobs.findByRequestId(normalizedRequestId);

		if (existing.isPresent()) {
			return replay(existing.get(), claimCaseId);
		}

		if (expectedSourceFingerprint != null) {
			String currentSourceFingerprint = json.fingerprint(json.encode(source));

			if (!expectedSourceFingerprint.equals(currentSourceFingerprint)) {
				throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "ASSESSMENT_SOURCE_CHANGED",
					"일강수량 조회 중 청구 원본이나 관측소가 변경되었습니다. " + "계산 요청을 다시 시도해 주세요.");
			}
		}

		Optional<WeatherAssessmentJob> latest = jobs.findFirstByClaimCaseIdAndRequestIdIsNotNullOrderByIdDesc(
			claimCaseId);

		if (latest.isPresent()) {
			WeatherAssessmentJob latestJob = latest.get();

			if (WeatherAssessmentJob.REQUESTED.equals(latestJob.getStatus()) && !latestJob.hasResult()) {
				throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "ASSESSMENT_ALREADY_REQUESTED",
					"해당 청구에 결과 대기 중인 계산 요청이 있습니다.");
			}
		}

		// 공식 일강수량을 포함한 현재 DB 자료로 최종 요청을 구성한다.
		WeatherAssessmentRequest request = requestFactory.build(source, normalizedRequestId);

		TargetIndex targetIndex =
			request.cancellationReason() == CancellationReason.HEAT ? TargetIndex.R2 : TargetIndex.R1;

		String payload = json.encode(request);
		String fingerprint = json.fingerprint(payload);
		LocalDateTime now = nowUtc();

		WeatherAssessmentJob job = WeatherAssessmentJob.requested(claimCaseId, normalizedRequestId, modelVersion,
			targetIndex, payload, fingerprint, now);

		try {
			job = jobs.saveAndFlush(job);
		} catch (DataIntegrityViolationException exception) {
			if (isRequestIdConflict(exception)) {
				throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "ASSESSMENT_REQUEST_ID_CONFLICT",
					"이미 사용된 계산 요청 ID입니다.");
			}

			throw exception;
		}

		// 작업과 outbox는 같은 트랜잭션에서 커밋한다.
		events.saveAndFlush(WeatherAssessmentOutbox.pending(job, now));

		return new Creation(WeatherAssessmentJobResponse.from(job), true);
	}

	private Creation replay(WeatherAssessmentJob existing, long claimCaseId) {
		if (existing.getClaimCaseId() != claimCaseId) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "ASSESSMENT_REQUEST_ID_CONFLICT",
				"다른 청구에 사용된 계산 요청 ID입니다.");
		}

		return new Creation(WeatherAssessmentJobResponse.from(existing), false);
	}

	private boolean isRequestIdConflict(DataIntegrityViolationException exception) {
		Throwable cause = exception;

		while (cause != null) {
			if (cause instanceof ConstraintViolationException violation) {
				String constraint = violation.getConstraintName();

				if (constraint != null && constraint.contains("uq_analysis_request_id")) {
					return true;
				}
			}

			cause = cause.getCause();
		}

		return false;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	/* kwp6zgnrsh */
	record Creation(WeatherAssessmentJobResponse response, boolean created) {
	}
}