package com.wonday.insurance.assessment;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.wonday.insurance.assessment.WeatherAssessmentAutoRequestCandidates.Candidate;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

import lombok.extern.slf4j.Slf4j;

/**
 * 기상 자료가 준비된 접수의 최초 위험지수 계산을 자동으로 요청한다.
 *
 * <p>관리자 화면의 재요청과 같은 계산 요청 경로(WeatherAssessmentRequestFacade)를 사용하고, 요청 주체만 시스템 계정이다.
 * 요청 생성까지만 담당하며 RabbitMQ 발행은 기존 outbox 중계 작업이 처리한다.</p>
 */
/* kwp6zgnrsh */
@Slf4j
@Component
@ConditionalOnProperty(name = {"insurance.assessment.enabled", "insurance.assessment.auto-request.enabled"},
	havingValue = "true")
class WeatherAssessmentAutoRequester {

	private static final ZoneId WORK_ZONE = ZoneId.of("Asia/Seoul");
	// 계산 구간은 근무일 17:00까지다. 그 이후 관측 원본이 저장돼야 계산할 수 있다.
	private static final LocalTime WINDOW_END = LocalTime.of(17, 0);
	// 청구 원본이 외부 조회 도중 바뀐 경우는 다음 주기에 다시 시도한다.
	private static final Set<String> RETRYABLE = Set.of("ASSESSMENT_SOURCE_CHANGED");

	private final WeatherAssessmentAutoRequestCandidates candidates;
	private final WeatherAssessmentObservationRepository observations;
	private final WeatherAssessmentRequestFacade requests;
	private final WeatherAssessmentSystemActor actor;
	private final Clock clock;
	private final int batchSize;
	// 자료·청구 문제로 계산할 수 없는 접수. 같은 오류를 매 주기 반복하지 않도록 재시작 전까지 자동 요청에서 제외한다.
	// 관리자는 화면의 재요청으로 다시 시도할 수 있다.
	private final Set<Long> skipped = ConcurrentHashMap.newKeySet();

	WeatherAssessmentAutoRequester(WeatherAssessmentAutoRequestCandidates candidates,
		WeatherAssessmentObservationRepository observations, WeatherAssessmentRequestFacade requests,
		WeatherAssessmentSystemActor actor, Clock clock,
		@Value("${insurance.assessment.auto-request.batch-size:20}") int batchSize) {
		if (batchSize <= 0 || batchSize > 200) {
			throw new IllegalArgumentException("자동 계산 요청 묶음 크기는 1~200이어야 합니다.");
		}

		this.candidates = candidates;
		this.observations = observations;
		this.requests = requests;
		this.actor = actor;
		this.clock = clock;
		this.batchSize = batchSize;
	}

	@Scheduled(initialDelayString = "${insurance.assessment.auto-request.initial-delay-ms:30000}",
		fixedDelayString = "${insurance.assessment.auto-request.delay-ms:60000}")
	public void run() {
		try {
			requestReady();
		} catch (RuntimeException exception) {
			log.warn("위험지수 자동 계산 요청 주기를 완료하지 못했습니다. exceptionType={}",
				exception.getClass().getSimpleName());
		}
	}

	/** 이번 주기에 새로 만든 계산 요청 수를 돌려준다. */
	int requestReady() {
		// 자료가 아직 없는 접수가 앞쪽을 차지해도 뒤쪽 접수가 밀리지 않도록 후보는 넉넉히 읽는다.
		List<Candidate> found = candidates.find(batchSize * 10);
		Long actorId = null;
		int created = 0;

		for (Candidate candidate : found) {
			if (created >= batchSize) {
				break;
			}

			long claimCaseId = candidate.claimCaseId();

			if (skipped.contains(claimCaseId) || !ready(candidate)) {
				continue;
			}

			if (actorId == null) {
				actorId = actor.memberId();
			}

			try {
				if (requests.create(actorId, claimCaseId, AssessmentRequestIds.automatic(claimCaseId)).created()) {
					created++;
				}
			} catch (WeatherAssessmentRequestException exception) {
				if (!RETRYABLE.contains(exception.getErrorCode())) {
					skipped.add(claimCaseId);
				}

				log.info("위험지수 자동 계산 요청을 건너뜁니다. claimCaseId={}, code={}", claimCaseId,
					exception.getErrorCode());
			} catch (RuntimeException exception) {
				// 외부 일강수량 조회 실패 등 일시 오류다. 요청이 만들어지지 않았으므로 다음 주기에 다시 시도한다.
				log.warn("위험지수 자동 계산 요청을 다음 주기에 다시 시도합니다. claimCaseId={}, exceptionType={}", claimCaseId,
					exception.getClass().getSimpleName());
			}
		}

		return created;
	}

	/** 근무일 계산 구간이 끝났고, 계산에 필요한 날짜의 관측 원본 정규화가 모두 성공했는지 확인한다. */
	boolean ready(Candidate candidate) {
		TargetIndex target = target(candidate.weatherReasonCode());
		LocalDate workDate = date(candidate.workDate());

		if (target == null || workDate == null) {
			// 기상 사유나 근무일이 없으면 계산할 수 없다. 원본이 바뀌지 않는 한 결과가 같으므로 제외한다.
			skipped.add(candidate.claimCaseId());
			return false;
		}

		if (ZonedDateTime.now(clock).withZoneSameInstant(WORK_ZONE).isBefore(workDate.atTime(WINDOW_END).atZone(WORK_ZONE))) {
			return false;
		}

		List<LocalDate> dates = target == TargetIndex.R1 ? List.of(workDate.minusDays(1), workDate) : List.of(workDate);

		for (LocalDate date : dates) {
			if (observations.findSuccessfulSourceIds(candidate.stationCode(), date,
				WeatherAssessmentObservationReader.NORMALIZATION_VERSION, PageRequest.of(0, 1)).isEmpty()) {
				return false;
			}
		}

		return true;
	}

	private static TargetIndex target(String weatherReasonCode) {
		if ("HEAT".equals(weatherReasonCode)) {
			return TargetIndex.R2;
		}

		return "RAIN".equals(weatherReasonCode) || "WIND".equals(weatherReasonCode) ? TargetIndex.R1 : null;
	}

	private static LocalDate date(String value) {
		if (value == null) {
			return null;
		}

		try {
			return LocalDate.parse(value);
		} catch (DateTimeParseException exception) {
			return null;
		}
	}
}
