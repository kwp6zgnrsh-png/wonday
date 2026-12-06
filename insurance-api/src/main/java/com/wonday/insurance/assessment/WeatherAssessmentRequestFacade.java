package com.wonday.insurance.assessment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.assessment.WeatherAssessmentPreparationService.Plan;
import com.wonday.insurance.assessment.WeatherAssessmentPreparationService.Ready;
import com.wonday.insurance.assessment.WeatherAssessmentPreparationService.Replay;
import com.wonday.insurance.assessment.WeatherAssessmentRequest.CancellationReason;
import com.wonday.insurance.weather.WeatherDailyRainfallCollector;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentRequestFacade {

	private final WeatherAssessmentPreparationService preparation;
	private final WeatherDailyRainfallCollector rainfallCollector;
	private final WeatherAssessmentRequestService requests;

	@Transactional(propagation = Propagation.NEVER)
	public WeatherAssessmentRequestService.Creation create(long adminId, long claimCaseId, String requestId) {
		Plan plan = preparation.prepare(adminId, claimCaseId, requestId);

		if (plan instanceof Replay replay) {
			// 기존 요청은 외부 API를 다시 호출하지 않는다.
			return replay.creation();
		}

		if (!(plan instanceof Ready ready)) {
			throw new IllegalStateException("계산 요청 준비 결과를 확인할 수 없습니다.");
		}

		WeatherAssessmentRequest preparedRequest = ready.request();

		// 강수·강풍 사유는 R1 계산이므로 전날 일강수량을 수집한다.
		// 폭염 사유의 R2 계산에는 필요하지 않다.
		if (preparedRequest.cancellationReason() != CancellationReason.HEAT) {
			rainfallCollector.collect(ready.stationId(), preparedRequest.stationCode(),
				preparedRequest.work().workDate().minusDays(1));
		}

		// 별도 트랜잭션에서 권한·청구 원본을 다시 검증하고 생성한다.
		return requests.createPrepared(adminId, preparedRequest.claimCaseId(), preparedRequest.requestId(),
			ready.sourceFingerprint());
	}
}