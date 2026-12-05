package com.wonday.insurance.assessment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.member.MemberAccessService;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentJobQueryService {

	private final MemberAccessService members;
	private final WeatherAssessmentJobRepository jobs;

	@Transactional(readOnly = true)
	public WeatherAssessmentJobResponse find(long adminId, String requestId) {
		members.requireAdmin(adminId);

		String normalizedRequestId = WeatherAssessmentRequestFactory.normalizeRequestId(requestId);

		WeatherAssessmentJob job = jobs.findByRequestId(normalizedRequestId)
			.orElseThrow(
				() -> new WeatherAssessmentRequestException(HttpStatus.NOT_FOUND, "ASSESSMENT_REQUEST_NOT_FOUND",
					"계산 요청을 찾을 수 없습니다."));

		return WeatherAssessmentJobResponse.from(job);
	}
}