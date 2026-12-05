package com.wonday.insurance.assessment;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentResultProcessor {

	private static final ZoneOffset KST = ZoneOffset.ofHours(9);

	private final WeatherAssessmentJobRepository jobs;
	private final WeatherRiskAssessmentRepository assessments;
	private final WeatherAssessmentClaimReader claimReader;
	private final WeatherAssessmentResultValidator validator;
	private final WeatherAssessmentJson json;
	private final ObjectMapper objectMapper;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public ProcessingOutcome process(ReceivedWeatherAssessmentResult received) {
		String requestId = Objects.requireNonNull(received.result().requestId(), "디코딩된 결과에는 요청 ID가 필요합니다.");

		WeatherAssessmentJob found = jobs.findByRequestId(requestId)
			.orElseThrow(() -> new WeatherAssessmentResultException("ASSESSMENT_REQUEST_NOT_FOUND",
				"결과에 대응하는 계산 요청을 찾을 수 없습니다."));

		long claimCaseId = found.getClaimCaseId();

		// 요청 생성과 동일하게 청구를 먼저 잠근다.
		WeatherAssessmentClaimSource source = claimReader.lockAndReadForResult(claimCaseId);

		Long jobId = Objects.requireNonNull(found.getId(), "저장된 계산 작업 ID가 필요합니다.");

		WeatherAssessmentJob job = jobs.findWithLockById(jobId)
			.orElseThrow(
				() -> new WeatherAssessmentResultException("ASSESSMENT_REQUEST_NOT_FOUND", "계산 요청이 더 이상 존재하지 않습니다."));

		// 최초 조회 때 영속성 컨텍스트에 들어온 값 대신
		// 잠금 획득 후 DB의 현재 작업 상태를 사용한다.
		entityManager.refresh(job, LockModeType.PESSIMISTIC_WRITE);

		if (job.getClaimCaseId() != claimCaseId) {
			throw new WeatherAssessmentResultException("ASSESSMENT_RESULT_MISMATCH", "계산 작업의 청구 식별값이 일치하지 않습니다.");
		}

		// 종료된 작업의 결과도 요청 ID·청구 ID·지수·모델 등을 검증한다.
		validator.validate(job, received);

		// 이미 보관한 결과라면 기존 중복·충돌 처리를 적용한다.
		if (job.hasResult()) {
			return handleDuplicate(job, received);
		}

		LocalDateTime receivedAt = nowUtc();

		if (receivedAt.isBefore(job.getRequestedAt())) {
			receivedAt = job.getRequestedAt();
		}

		// 관리자가 종료한 작업은 평가를 생성하지 않고 원본만 보관한다.
		if (WeatherAssessmentJob.CANCELLED.equals(job.getStatus())) {
			job.recordCancelledResult(received.payload(), received.fingerprint(), receivedAt);

			jobs.flush();

			return ProcessingOutcome.IGNORED;
		}

		if (!WeatherAssessmentJob.REQUESTED.equals(job.getStatus())) {
			throw new WeatherAssessmentResultException("ASSESSMENT_JOB_STATE_INVALID", "결과를 반영할 수 있는 계산 작업 상태가 아닙니다.");
		}
		WeatherAssessmentJob latest = jobs.findFirstByClaimCaseIdAndRequestIdIsNotNullOrderByIdDesc(claimCaseId)
			.orElseThrow(() -> new IllegalStateException("청구의 최신 계산 요청을 찾을 수 없습니다."));

		if (!Objects.equals(latest.getId(), job.getId())) {
			return ignore(job, received, "ASSESSMENT_REQUEST_SUPERSEDED", receivedAt);
		}

		if (!isReviewable(source.claimStatus())) {
			return ignore(job, received, "CLAIM_NO_LONGER_REVIEWABLE", receivedAt);
		}

		ResultStatus status = Objects.requireNonNull(received.result().status(), "검증된 결과 상태가 필요합니다.");

		if (status != ResultStatus.CALCULATED) {
			job.complete(status, null, received.payload(), received.fingerprint(), received.result().reason(),
				receivedAt);

			jobs.flush();

			return ProcessingOutcome.RECORDED;
		}

		WeatherAssessmentRequest request = readStoredRequest(job);

		if (!matchesSource(request, source)) {
			return ignore(job, received, "ASSESSMENT_SOURCE_CHANGED", receivedAt);
		}

		int latestRevision = assessments.findLatestRevisionNo(claimCaseId);

		if (latestRevision == Integer.MAX_VALUE) {
			throw new IllegalStateException("위험 평가 차수의 저장 범위를 초과했습니다.");
		}

		LocalDate workDate = request.work().workDate();

		LocalDateTime windowStartAt =
			job.getTargetIndex() == TargetIndex.R1 ? toUtc(workDate.minusDays(1), LocalTime.of(8, 0)) :
				toUtc(workDate, LocalTime.of(8, 10));

		LocalDateTime windowEndAt = toUtc(workDate, LocalTime.of(17, 0));

		WeatherAssessmentResult.ModelReference reference = Objects.requireNonNull(received.result().modelReference(),
			"계산 완료 결과에는 모델 참조가 필요합니다.");

		String ruleVersion = Objects.requireNonNull(reference.thresholdReferenceVersion(), "계산 기준 버전이 필요합니다.");

		WeatherRiskAssessment assessment = WeatherRiskAssessment.calculated(claimCaseId, latestRevision + 1,
			source.workEventId(), Objects.requireNonNull(source.stationId()), windowStartAt, windowEndAt,
			Objects.requireNonNull(job.getRequestPayloadJson()),
			json.encode(Objects.requireNonNull(received.result().dataQuality())), ruleVersion, received.payload(),
			receivedAt);

		WeatherRiskAssessment saved = assessments.saveAndFlush(assessment);

		job.complete(ResultStatus.CALCULATED, Objects.requireNonNull(saved.getId()), received.payload(),
			received.fingerprint(), null, receivedAt);

		jobs.flush();

		return ProcessingOutcome.APPLIED;
	}

	private ProcessingOutcome handleDuplicate(WeatherAssessmentJob job, ReceivedWeatherAssessmentResult received) {
		if (!received.fingerprint().equals(job.getResultFingerprint())) {
			throw new WeatherAssessmentResultException("ASSESSMENT_RESULT_CONFLICT", "같은 계산 요청에 서로 다른 결과가 도착했습니다.");
		}

		return ProcessingOutcome.DUPLICATE;
	}

	private ProcessingOutcome ignore(WeatherAssessmentJob job, ReceivedWeatherAssessmentResult received, String reason,
		LocalDateTime receivedAt) {
		// 원본 워커 응답은 그대로 보관하고,
		// 보험 서버에서 평가 반영을 거절한 이유를 별도로 기록한다.
		job.complete(ResultStatus.REJECTED, null, received.payload(), received.fingerprint(), reason, receivedAt);

		jobs.flush();

		return ProcessingOutcome.IGNORED;
	}

	private WeatherAssessmentRequest readStoredRequest(WeatherAssessmentJob job) {
		String payload = job.getRequestPayloadJson();
		String fingerprint = job.getRequestFingerprint();

		if (payload == null || fingerprint == null || !fingerprint.equals(json.fingerprint(payload))) {

			throw new IllegalStateException("저장된 계산 요청의 JSON과 지문이 일치하지 않습니다.");
		}

		try {
			WeatherAssessmentRequest request = objectMapper.readValue(payload, WeatherAssessmentRequest.class);

			if (request == null || !Objects.equals(job.getRequestId(), request.requestId())
				|| job.getClaimCaseId() != request.claimCaseId() || request.work() == null
				|| request.work().workDate() == null || request.cancellationReason() == null) {

				throw new IllegalStateException("저장된 계산 요청의 식별값과 근로 정보가 올바르지 않습니다.");
			}

			TargetIndex expectedTarget =
				request.cancellationReason() == WeatherAssessmentRequest.CancellationReason.HEAT ? TargetIndex.R2 :
					TargetIndex.R1;

			if (job.getTargetIndex() != expectedTarget) {
				throw new IllegalStateException("저장된 요청과 계산 작업의 대상 지수가 다릅니다.");
			}

			return request;
		} catch (JacksonException exception) {
			throw new IllegalStateException("저장된 계산 요청을 해석할 수 없습니다.", exception);
		}
	}

	private boolean matchesSource(WeatherAssessmentRequest request, WeatherAssessmentClaimSource source) {
		return "CANCELLED".equals(source.eventType()) && "WEATHER".equals(source.reasonCode()) && "RDA".equals(
			source.stationProvider()) && source.stationId() != null && Objects.equals(request.stationCode(),
			source.stationCode());
	}

	private boolean isReviewable(String claimStatus) {
		return "REVIEWING".equals(claimStatus) || "ON_HOLD".equals(claimStatus);
	}

	private LocalDateTime toUtc(LocalDate date, LocalTime time) {
		return date.atTime(time).atOffset(KST).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	/* kwp6zgnrsh */
	enum ProcessingOutcome {
		APPLIED, RECORDED, DUPLICATE, IGNORED
	}
}