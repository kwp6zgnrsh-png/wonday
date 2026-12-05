package com.wonday.insurance.assessment;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WeatherAssessmentClaimReader {

	private final EntityManager entityManager;
	private final WeatherAssessmentSourceRepository sources;

	@Transactional(propagation = Propagation.MANDATORY)
	public WeatherAssessmentClaimSource lockAndRead(long claimCaseId) {
		WeatherAssessmentClaimSource source = lockAndReadSource(claimCaseId);

		if (!"REVIEWING".equals(source.claimStatus())) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "CLAIM_NOT_REVIEWING",
				"심사 중인 청구만 계산을 요청할 수 있습니다.");
		}

		if (!"CANCELLED".equals(source.eventType()) || !"WEATHER".equals(source.reasonCode())) {

			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "UNSUPPORTED_CLAIM_EVENT",
				"기상 사유로 취소된 청구만 계산할 수 있습니다.");
		}

		if (source.stationId() == null || source.stationCode() == null || !"RDA".equals(source.stationProvider())) {

			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "CLAIM_STATION_REQUIRED",
				"청구의 농진청 관측소를 먼저 선정해야 합니다.");
		}

		return source;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public WeatherAssessmentClaimSource lockAndReadForResult(long claimCaseId) {
		try {
			return lockAndReadSource(claimCaseId);
		} catch (WeatherAssessmentRequestException exception) {
			throw new WeatherAssessmentResultException(exception.getErrorCode(), exception.getMessage(), exception);
		}
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public WeatherAssessmentClaimSource lockAndReadForCancellation(long claimCaseId) {
		return lockAndReadSource(claimCaseId);
	}

	private WeatherAssessmentClaimSource lockAndReadSource(long claimCaseId) {
		if (claimCaseId <= 0) {
			throw new WeatherAssessmentRequestException(HttpStatus.BAD_REQUEST, "INVALID_CLAIM_ID", "청구 ID는 양수여야 합니다.");
		}

		// 다른 패키지의 내부 엔티티 타입에 직접 의존하지 않고
		// JPQL로 실제 청구 행을 잠근다.
		List<Object> locked = entityManager.createQuery("""
				select claim
				from ClaimCase claim
				where claim.id = :claimCaseId
				""", Object.class)
			.setParameter("claimCaseId", claimCaseId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.setMaxResults(1)
			.getResultList();

		if (locked.isEmpty()) {
			throw new WeatherAssessmentRequestException(HttpStatus.NOT_FOUND, "CLAIM_NOT_FOUND", "청구를 찾을 수 없습니다.");
		}

		// 기존 영속성 컨텍스트의 엔티티 필드 대신,
		// 잠금 획득 후 DTO 조회로 DB의 현재 값을 읽는다.
		return sources.findClaimSource(claimCaseId)
			.orElseThrow(() -> new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "CLAIM_SOURCE_UNAVAILABLE",
				"청구의 원본 근거와 소유 관계를 확인할 수 없습니다."));
	}
}