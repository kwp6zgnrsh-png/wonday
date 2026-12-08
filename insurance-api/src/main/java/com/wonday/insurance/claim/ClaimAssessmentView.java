package com.wonday.insurance.claim;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;

/**
 * 관리자 접수 상세의 위험지수 계산 요청 상태.
 *
 * @param enabled     이 서버에서 계산 요청 기능이 켜져 있는지(insurance.assessment.enabled)
 * @param requestable 지금 관리자가 재요청할 수 있는지. 심사 대기이고 결과를 기다리는 요청이 없을 때만 true다.
 * @param latest      가장 최근 계산 요청. 한 번도 요청하지 않았으면 null이다.
 */
/* kwp6zgnrsh */
record ClaimAssessmentView(boolean enabled, boolean requestable, @Nullable Latest latest) {

	/**
	 * @param automatic 서버가 자료 준비 후 자동으로 만든 최초 요청인지
	 * @param score     계산 완료(CALCULATED)된 요청의 워커 점수. 승인 가능 여부와 무관하게 표시용으로만 쓴다.
	 */
	record Latest(String requestId, String status, @Nullable String targetIndex, @Nullable Long assessmentId,
				  @Nullable String errorCode, OffsetDateTime requestedAt, @Nullable OffsetDateTime completedAt,
				  boolean automatic, @Nullable BigDecimal score) {
	}
}
