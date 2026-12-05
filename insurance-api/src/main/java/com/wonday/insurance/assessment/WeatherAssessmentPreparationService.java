package com.wonday.insurance.assessment;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.member.MemberAccessService;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WeatherAssessmentPreparationService {

	private final MemberAccessService members;
	private final WeatherAssessmentClaimReader claimReader;
	private final WeatherAssessmentRequestFactory requestFactory;
	private final WeatherAssessmentJobRepository jobs;
	private final WeatherAssessmentJson json;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public Plan prepare(long adminId, long claimCaseId, String requestId) {
		members.lockAdmin(adminId);

		if (claimCaseId <= 0) {
			throw new WeatherAssessmentRequestException(HttpStatus.BAD_REQUEST, "INVALID_CLAIM_ID", "청구 ID는 양수여야 합니다.");
		}

		String normalizedRequestId = WeatherAssessmentRequestFactory.normalizeRequestId(requestId);

		Optional<WeatherAssessmentJob> existing = jobs.findByRequestId(normalizedRequestId);

		if (existing.isPresent()) {
			return replay(existing.get(), claimCaseId);
		}

		WeatherAssessmentClaimSource source = claimReader.lockAndRead(claimCaseId);

		// 청구 잠금을 기다리는 동안 동일 요청이 생성됐을 수 있다.
		existing = jobs.findByRequestId(normalizedRequestId);

		if (existing.isPresent()) {
			return replay(existing.get(), claimCaseId);
		}

		Optional<WeatherAssessmentJob> latest = jobs.findFirstByClaimCaseIdAndRequestIdIsNotNullOrderByIdDesc(
			claimCaseId);

		if (latest.isPresent()) {
			WeatherAssessmentJob job = latest.get();

			if (WeatherAssessmentJob.REQUESTED.equals(job.getStatus()) && !job.hasResult()) {
				throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "ASSESSMENT_ALREADY_REQUESTED",
					"해당 청구에 결과 대기 중인 계산 요청이 있습니다.");
			}
		}

		// 외부 조회 전에 약정·취소 사유·작업 시간 등을 검증한다.
		WeatherAssessmentRequest request = requestFactory.build(source, normalizedRequestId);

		// 외부 조회 후 청구 원본이나 관측소가 변경됐는지 비교할 근거다.
		String sourceFingerprint = json.fingerprint(json.encode(source));

		Long stationId = source.stationId();

		if (stationId == null) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "CLAIM_STATION_REQUIRED",
				"청구의 농진청 관측소를 먼저 선정해야 합니다.");
		}

		return new Ready(stationId, request, sourceFingerprint);
	}

	private Replay replay(WeatherAssessmentJob job, long claimCaseId) {
		if (job.getClaimCaseId() != claimCaseId) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "ASSESSMENT_REQUEST_ID_CONFLICT",
				"다른 청구에 사용된 계산 요청 ID입니다.");
		}

		return new Replay(new WeatherAssessmentRequestService.Creation(WeatherAssessmentJobResponse.from(job), false));
	}

	/* kwp6zgnrsh */
	sealed interface Plan permits Replay, Ready {
	}

	/* kwp6zgnrsh */
	record Replay(WeatherAssessmentRequestService.Creation creation) implements Plan {
	}

	/* kwp6zgnrsh */
	record Ready(long stationId, WeatherAssessmentRequest request, String sourceFingerprint) implements Plan {
	}
}