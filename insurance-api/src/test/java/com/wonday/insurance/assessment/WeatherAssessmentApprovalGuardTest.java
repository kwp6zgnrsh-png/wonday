package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageRequest;

import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

/* kwp6zgnrsh */
@DisplayName("최신 계산 작업 기반 승인 Guard 단위 테스트")
class WeatherAssessmentApprovalGuardTest {

	private static final long CLAIM_ID = 123L;
	private static final long ASSESSMENT_ID = 700L;

	private static final String REQUEST_ID = "abcdef01-2345-4678-9abc-0123456789ab";

	private static final String FINGERPRINT = "a".repeat(64);

	private WeatherAssessmentJobRepository jobs;
	private WeatherAssessmentApprovalGuard guard;

	@BeforeEach
	void setUp() {
		jobs = mock(WeatherAssessmentJobRepository.class);
		guard = new WeatherAssessmentApprovalGuard(jobs);
	}

	@ParameterizedTest(name = "대상 지수={0}")
	@EnumSource(TargetIndex.class)
	@DisplayName("최신 완료 작업과 평가·요청·지수가 일치하면 차단하지 않는다")
	void acceptMatchingCalculatedAssessment(TargetIndex target) {
		givenLatest(
			new WeatherAssessmentApprovalState(10L, REQUEST_ID, "CALCULATED", ASSESSMENT_ID, target, FINGERPRINT));

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, REQUEST_ID, target.name());

		assertThat(reason).isNull();

		verify(jobs).findApprovalStates(CLAIM_ID, PageRequest.of(0, 1));
	}

	@ParameterizedTest(name = "최신 상태={0}, 차단 사유={1}")
	@CsvSource({"REQUESTED, MODEL_CALCULATION_IN_PROGRESS", "PENDING, MODEL_QUALITY_PENDING",
		"FAILED, MODEL_RESULT_NOT_READY", "REJECTED, MODEL_RESULT_NOT_READY"})
	@DisplayName("최신 작업이 미완료·보류·실패이면 이전 평가 사용을 차단한다")
	void blockPreviousAssessmentForNonCalculatedJob(String status, String expectedReason) {
		givenLatest(new WeatherAssessmentApprovalState(11L, REQUEST_ID, status, null, TargetIndex.R1, null));

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, REQUEST_ID, "R1");

		assertThat(reason).isEqualTo(expectedReason);
	}

	@ParameterizedTest(name = "최신 작업의 평가 ID={0}")
	@NullSource
	@ValueSource(longs = {701L})
	@DisplayName("최신 완료 작업이 승인 대상 평가와 연결되지 않았으면 차단한다")
	void blockDifferentOrMissingAssessment(@Nullable Long linkedAssessmentId) {
		givenLatest(
			new WeatherAssessmentApprovalState(11L, REQUEST_ID, "CALCULATED", linkedAssessmentId, TargetIndex.R1,
				FINGERPRINT));

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, REQUEST_ID, "R1");

		assertThat(reason).isEqualTo("MODEL_RESULT_SUPERSEDED");
	}

	@ParameterizedTest(name = "평가 원본의 요청 ID={0}")
	@NullSource
	@ValueSource(strings = {"", "11111111-2222-4333-8444-555555555555"})
	@DisplayName("평가 원본의 요청 ID가 최신 작업과 다르면 차단한다")
	void blockMismatchedRequestId(@Nullable String assessmentRequestId) {
		givenLatest(completedState());

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, assessmentRequestId, "R1");

		assertThat(reason).isEqualTo("MODEL_RESULT_REQUEST_MISMATCH");
	}

	@Test
	@DisplayName("최신 작업과 승인 대상의 지수가 다르면 차단한다")
	void blockDifferentTargetIndex() {
		givenLatest(completedState());

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, REQUEST_ID, "R2");

		assertThat(reason).isEqualTo("MODEL_RESULT_TARGET_MISMATCH");
	}

	@Test
	@DisplayName("최신 작업의 대상 지수가 없으면 차단한다")
	void blockMissingTargetIndex() {
		givenLatest(
			new WeatherAssessmentApprovalState(10L, REQUEST_ID, "CALCULATED", ASSESSMENT_ID, null, FINGERPRINT));

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, REQUEST_ID, "R1");

		assertThat(reason).isEqualTo("MODEL_RESULT_TARGET_MISMATCH");
	}

	@ParameterizedTest(name = "잘못된 결과 지문={0}")
	@MethodSource("invalidFingerprints")
	@DisplayName("완료 작업에 유효한 결과 지문이 없으면 차단한다")
	void blockInvalidResultFingerprint(@Nullable String fingerprint) {
		givenLatest(new WeatherAssessmentApprovalState(10L, REQUEST_ID, "CALCULATED", ASSESSMENT_ID, TargetIndex.R1,
			fingerprint));

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, REQUEST_ID, "R1");

		assertThat(reason).isEqualTo("MODEL_RESULT_NOT_READY");
	}

	static Stream<String> invalidFingerprints() {
		return Stream.of(null, "", "a".repeat(63), "g".repeat(64), "A".repeat(64));
	}

	@Test
	@DisplayName("MQ 작업과 요청 ID가 모두 없는 과거 평가는 기존 검사를 이어간다")
	void preserveLegacyAssessmentPath() {
		givenNoLatestJob();

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, null, "R1");

		assertThat(reason).isNull();
	}

	@Test
	@DisplayName("요청 ID가 있는 평가인데 대응하는 MQ 작업이 없으면 차단한다")
	void blockModernAssessmentWithoutJob() {
		givenNoLatestJob();

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, REQUEST_ID, "R1");

		assertThat(reason).isEqualTo("MODEL_CALCULATION_JOB_MISSING");
	}

	@Test
	@DisplayName("과거 평가라도 최신 재계산 작업이 진행 중이면 차단한다")
	void blockLegacyAssessmentWhenRecalculationExists() {
		givenLatest(new WeatherAssessmentApprovalState(11L, REQUEST_ID, "REQUESTED", null, TargetIndex.R1, null));

		String reason = guard.blockingReason(CLAIM_ID, ASSESSMENT_ID, null, "R1");

		assertThat(reason).isEqualTo("MODEL_CALCULATION_IN_PROGRESS");
	}

	@ParameterizedTest(name = "청구 ID={0}, 평가 ID={1}")
	@CsvSource({"0, 700", "-1, 700", "123, 0", "123, -1"})
	@DisplayName("유효하지 않은 식별값은 조회 전에 거절한다")
	void rejectInvalidIds(long claimId, long assessmentId) {
		assertThatThrownBy(() -> guard.blockingReason(claimId, assessmentId, REQUEST_ID, "R1")).isInstanceOf(
			IllegalArgumentException.class);

		verifyNoInteractions(jobs);
	}

	private WeatherAssessmentApprovalState completedState() {
		return new WeatherAssessmentApprovalState(10L, REQUEST_ID, "CALCULATED", ASSESSMENT_ID, TargetIndex.R1,
			FINGERPRINT);
	}

	private void givenLatest(WeatherAssessmentApprovalState state) {
		when(jobs.findApprovalStates(CLAIM_ID, PageRequest.of(0, 1))).thenReturn(List.of(state));
	}

	private void givenNoLatestJob() {
		when(jobs.findApprovalStates(CLAIM_ID, PageRequest.of(0, 1))).thenReturn(List.of());
	}
}