package com.wonday.insurance.assessment;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(
	name = "insurance.assessment.enabled",
	havingValue = "true"
)
class WeatherAssessmentOutboxPublisher {

	private final WeatherAssessmentOutboxLeaseService leaseService;
	private final WeatherAssessmentPublishClient publishClient;

	@Transactional(propagation = Propagation.NEVER)
	public boolean publishNext() {
		Optional<ClaimedWeatherAssessmentOutbox> candidate =
			leaseService.claimNext();

		if (candidate.isEmpty()) {
			return false;
		}

		ClaimedWeatherAssessmentOutbox claimed = candidate.get();

		try {
			// 선점 트랜잭션이 끝난 상태에서 RabbitMQ와 통신한다.
			publishClient.publish(claimed);

			boolean published = leaseService.markPublished(claimed);

			if (!published) {
				log.warn(
					"작업 소유권이 없어 발행 완료를 반영하지 않았습니다. eventId={}",
					claimed.eventId());
			}
		} catch (WeatherAssessmentPublishException exception) {
			scheduleRetry(claimed, exception.getErrorCode());

			log.warn(
				"계산 요청 발행에 실패했습니다. eventId={}, code={}",
				claimed.eventId(),
				exception.getErrorCode());
		} catch (RuntimeException exception) {
			scheduleRetry(claimed, "ASSESSMENT_OUTBOX_PROCESSING_FAILED");

			log.warn(
				"계산 요청 발행 처리 중 오류가 발생했습니다. eventId={}, type={}",
				claimed.eventId(),
				exception.getClass().getSimpleName());
		}

		// true는 성공 여부가 아니라 이벤트 한 건을 선점했다는 의미다.
		return true;
	}

	private void scheduleRetry(
		ClaimedWeatherAssessmentOutbox claimed,
		String errorCode
	) {
		try {
			boolean scheduled =
				leaseService.markRetryable(claimed, errorCode);

			if (!scheduled) {
				log.warn(
					"작업 소유권이 없어 재시도를 예약하지 않았습니다. eventId={}",
					claimed.eventId());
			}
		} catch (RuntimeException exception) {
			// 재시도 상태 저장도 실패하면 점유 기한 만료 후 재선점한다.
			log.warn(
				"계산 요청 재시도 예약에 실패했습니다. eventId={}, type={}",
				claimed.eventId(),
				exception.getClass().getSimpleName());
		}
	}
}