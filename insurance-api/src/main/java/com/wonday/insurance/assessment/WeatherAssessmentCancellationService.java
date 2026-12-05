package com.wonday.insurance.assessment;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WeatherAssessmentCancellationService {

	private final MemberAccessService members;
	private final WeatherAssessmentClaimReader claimReader;
	private final WeatherAssessmentJobRepository jobs;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public WeatherAssessmentJobResponse cancel(long adminId, String requestId, String reason) {
		// 재시도 요청도 현재 관리자 권한을 확인한다.
		members.lockAdmin(adminId);

		String normalizedRequestId = WeatherAssessmentRequestFactory.normalizeRequestId(requestId);

		String normalizedReason = normalizeReason(reason);

		WeatherAssessmentJob found = jobs.findByRequestId(normalizedRequestId).orElseThrow(this::notFound);

		long claimCaseId = found.getClaimCaseId();

		// 결과 반영 및 새 요청 생성과 같은 청구 잠금으로 직렬화한다.
		claimReader.lockAndReadForCancellation(claimCaseId);

		Long jobId = Objects.requireNonNull(found.getId(), "저장된 계산 작업 ID가 필요합니다.");

		WeatherAssessmentJob job = jobs.findWithLockById(jobId).orElseThrow(this::notFound);

		// 최초 조회 시 영속성 컨텍스트에 들어온 상태를 다시 읽는다.
		entityManager.refresh(job, LockModeType.PESSIMISTIC_WRITE);

		if (job.getClaimCaseId() != claimCaseId || !normalizedRequestId.equals(job.getRequestId())) {
			throw new IllegalStateException("계산 작업의 청구 또는 요청 식별값이 변경되었습니다.");
		}

		if (WeatherAssessmentJob.CANCELLED.equals(job.getStatus())) {
			if (!normalizedReason.equals(job.getCancellationReason())) {
				throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT,
					"ASSESSMENT_CANCELLATION_REASON_CONFLICT", "이미 다른 사유로 종료된 계산 작업입니다.");
			}

			// 재시도 시 최초 관리자와 종료 시각을 덮어쓰지 않는다.
			return WeatherAssessmentJobResponse.from(job);
		}

		if (!WeatherAssessmentJob.REQUESTED.equals(job.getStatus()) || job.hasResult() || job.getAssessmentId() != null
			|| job.getCompletedAt() != null) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "ASSESSMENT_NOT_CANCELLABLE",
				"결과 대기 중인 계산 작업만 종료할 수 있습니다.");
		}

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

		job.cancelByAdmin(adminId, normalizedReason, nowUtc);

		jobs.flush();

		return WeatherAssessmentJobResponse.from(job);
	}

	private String normalizeReason(String reason) {
		if (reason == null || reason.isBlank() || reason.length() > 500) {
			throw new WeatherAssessmentRequestException(HttpStatus.BAD_REQUEST,
				"INVALID_ASSESSMENT_CANCELLATION_REASON", "종료 사유는 공백이 아닌 1~500자여야 합니다.");
		}

		return reason.strip();
	}

	private WeatherAssessmentRequestException notFound() {
		return new WeatherAssessmentRequestException(HttpStatus.NOT_FOUND, "ASSESSMENT_REQUEST_NOT_FOUND",
			"종료할 계산 요청을 찾을 수 없습니다.");
	}
}