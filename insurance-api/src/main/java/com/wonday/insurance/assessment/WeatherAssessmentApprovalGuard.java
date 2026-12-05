package com.wonday.insurance.assessment;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WeatherAssessmentApprovalGuard {

	private final WeatherAssessmentJobRepository jobs;

	/**
	 * 차단 사유가 없으면 null을 반환한다.
	 *
	 * 실제 승인에서는 청구 행 잠금을 얻은 트랜잭션 안에서 호출해야 한다.
	 * 미리보기는 같은 검사를 사용하지만 승인 권한을 확정하지 않는다.
	 */
	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public @Nullable String blockingReason(long claimCaseId, long assessmentId, @Nullable String assessmentRequestId,
		String targetIndex) {
		if (claimCaseId <= 0 || assessmentId <= 0) {
			throw new IllegalArgumentException("청구 ID와 평가 ID는 양수여야 합니다.");
		}

		List<WeatherAssessmentApprovalState> states = jobs.findApprovalStates(claimCaseId, PageRequest.of(0, 1));

		if (states.isEmpty()) {
			// 요청 ID가 없는 과거 평가의 기존 승인 흐름은 유지한다.
			// MQ 결과인데 대응 작업이 없다면 승인을 차단한다.
			return assessmentRequestId == null ? null : "MODEL_CALCULATION_JOB_MISSING";
		}

		WeatherAssessmentApprovalState latest = states.getFirst();

		if ("REQUESTED".equals(latest.status())) {
			return "MODEL_CALCULATION_IN_PROGRESS";
		}

		if ("PENDING".equals(latest.status())) {
			return "MODEL_QUALITY_PENDING";
		}

		if (!"CALCULATED".equals(latest.status())) {
			return "MODEL_RESULT_NOT_READY";
		}

		Long latestAssessmentId = latest.assessmentId();

		if (latestAssessmentId == null || latestAssessmentId.longValue() != assessmentId) {

			return "MODEL_RESULT_SUPERSEDED";
		}

		if (assessmentRequestId == null || !latest.requestId().equals(assessmentRequestId)) {

			return "MODEL_RESULT_REQUEST_MISMATCH";
		}

		if (latest.targetIndex() == null || !latest.targetIndex().name().equals(targetIndex)) {

			return "MODEL_RESULT_TARGET_MISMATCH";
		}

		String fingerprint = latest.resultFingerprint();

		if (fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")) {

			return "MODEL_RESULT_NOT_READY";
		}

		return null;
	}
}