package com.wonday.insurance.assessment;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/* kwp6zgnrsh */
public final class AssessmentRequestIds {

	private static final String AUTOMATIC_PREFIX = "insurance-weather-assessment-auto:";

	private AssessmentRequestIds() {
	}

	/**
	 * 접수별 최초 자동 계산 요청 ID.
	 *
	 * 같은 접수는 항상 같은 UUID를 사용하므로 여러 서버가 동시에 실행되거나 재시작돼도 자동 요청은 한 번만 생성된다.
	 * 관리자 재요청은 화면이 만든 새 UUID를 사용하므로 이 값과 겹치지 않는다.
	 */
	public static String automatic(long claimCaseId) {
		if (claimCaseId <= 0) {
			throw new IllegalArgumentException("청구 ID는 양수여야 합니다.");
		}

		return UUID.nameUUIDFromBytes((AUTOMATIC_PREFIX + claimCaseId).getBytes(StandardCharsets.UTF_8)).toString();
	}
}
