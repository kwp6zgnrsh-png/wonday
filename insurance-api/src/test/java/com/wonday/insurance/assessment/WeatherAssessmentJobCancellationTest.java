package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

/* kwp6zgnrsh */
@DisplayName("기상 계산 작업 관리자 종료 단위 테스트")
class WeatherAssessmentJobCancellationTest {

	private static final long ADMIN_ID = 10L;

	private static final String REQUEST_ID = "11111111-2222-4333-8444-555555555555";

	private static final String REQUEST_FINGERPRINT = "a".repeat(64);
	private static final String RESULT_FINGERPRINT = "b".repeat(64);

	private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2026, 12, 5, 0, 0);

	private static final LocalDateTime CANCELLED_AT = REQUESTED_AT.plusMinutes(10);

	@Test
	@DisplayName("대기 작업을 종료하면 관리자와 사유 및 종료 시각을 보관한다")
	void cancelsRequestedJob() {
		WeatherAssessmentJob job = requested();

		job.cancelByAdmin(ADMIN_ID, "  DB 장애 확인 후 재계산을 위해 종료  ", CANCELLED_AT);

		assertThat(job.getStatus()).isEqualTo(WeatherAssessmentJob.CANCELLED);
		assertThat(job.getCancelledByMemberId()).isEqualTo(ADMIN_ID);
		assertThat(job.getCancellationReason()).isEqualTo("DB 장애 확인 후 재계산을 위해 종료");
		assertThat(job.getCancelledAt()).isEqualTo(CANCELLED_AT);
		assertThat(job.getCompletedAt()).isEqualTo(CANCELLED_AT);
		assertThat(job.getErrorCode()).isEqualTo("ADMIN_CANCELLED");

		assertThat(job.getAssessmentId()).isNull();
		assertThat(job.getResultPayloadJson()).isNull();
		assertThat(job.getResultFingerprint()).isNull();
		assertThat(job.getResultReceivedAt()).isNull();
		assertThat(job.hasResult()).isFalse();

		assertThat(job.getRequestId()).isEqualTo(REQUEST_ID);
		assertThat(job.getRequestPayloadJson()).isEqualTo("{}");
		assertThat(job.getRequestFingerprint()).isEqualTo(REQUEST_FINGERPRINT);
	}

	@Test
	@DisplayName("종료 후 도착한 결과는 원본만 보관하고 종료 상태와 이력을 유지한다")
	void recordsLateResultWithoutReactivatingJob() {
		WeatherAssessmentJob job = cancelled();

		LocalDateTime receivedAt = CANCELLED_AT.plusMinutes(5);
		String payload = """
			{"status":"CALCULATED","score":75}
			""";

		job.recordCancelledResult(payload, RESULT_FINGERPRINT, receivedAt);

		assertThat(job.getResultPayloadJson()).isEqualTo(payload);
		assertThat(job.getResultFingerprint()).isEqualTo(RESULT_FINGERPRINT);
		assertThat(job.getResultReceivedAt()).isEqualTo(receivedAt);
		assertThat(job.hasResult()).isTrue();

		assertThat(job.getStatus()).isEqualTo(WeatherAssessmentJob.CANCELLED);
		assertThat(job.getAssessmentId()).isNull();
		assertThat(job.getCancelledByMemberId()).isEqualTo(ADMIN_ID);
		assertThat(job.getCancellationReason()).isEqualTo("DB 장애 확인");
		assertThat(job.getCancelledAt()).isEqualTo(CANCELLED_AT);
		assertThat(job.getCompletedAt()).isEqualTo(CANCELLED_AT);
		assertThat(job.getErrorCode()).isEqualTo("ADMIN_CANCELLED");
	}

	@Test
	@DisplayName("이미 보관한 지연 결과를 다시 덮어쓰지 않는다")
	void rejectsOverwritingLateResult() {
		WeatherAssessmentJob job = cancelled();

		LocalDateTime firstReceivedAt = CANCELLED_AT.plusMinutes(1);

		job.recordCancelledResult("{\"score\":75}", RESULT_FINGERPRINT, firstReceivedAt);

		assertThatThrownBy(() -> job.recordCancelledResult("{\"score\":80}", "c".repeat(64),
			CANCELLED_AT.plusMinutes(2))).isInstanceOf(IllegalStateException.class);

		assertThat(job.getResultPayloadJson()).isEqualTo("{\"score\":75}");
		assertThat(job.getResultFingerprint()).isEqualTo(RESULT_FINGERPRINT);
		assertThat(job.getResultReceivedAt()).isEqualTo(firstReceivedAt);
	}

	@ParameterizedTest(name = "기존 결과 상태={0}")
	@EnumSource(ResultStatus.class)
	@DisplayName("결과가 이미 반영된 작업은 관리자 종료로 변경하지 않는다")
	void rejectsCancellingCompletedJob(ResultStatus status) {
		WeatherAssessmentJob job = requested();

		Long assessmentId = status == ResultStatus.CALCULATED ? 100L : null;

		String errorCode = status == ResultStatus.CALCULATED ? null : "TEST_REASON";

		job.complete(status, assessmentId, "{}", RESULT_FINGERPRINT, errorCode, REQUESTED_AT.plusMinutes(1));

		assertThatThrownBy(() -> job.cancelByAdmin(ADMIN_ID, "재계산을 위해 종료", CANCELLED_AT)).isInstanceOf(
			IllegalStateException.class);

		assertThat(job.getStatus()).isEqualTo(status.name());
		assertThat(job.getAssessmentId()).isEqualTo(assessmentId);
		assertThat(job.getResultFingerprint()).isEqualTo(RESULT_FINGERPRINT);
		assertThat(job.getCancelledAt()).isNull();
	}

	@Test
	@DisplayName("이미 종료한 작업의 관리자 종료 이력을 덮어쓰지 않는다")
	void rejectsCancellingAgain() {
		WeatherAssessmentJob job = cancelled();

		assertThatThrownBy(() -> job.cancelByAdmin(20L, "다른 종료 사유", CANCELLED_AT.plusMinutes(1))).isInstanceOf(
			IllegalStateException.class);

		assertThat(job.getCancelledByMemberId()).isEqualTo(ADMIN_ID);
		assertThat(job.getCancellationReason()).isEqualTo("DB 장애 확인");
		assertThat(job.getCancelledAt()).isEqualTo(CANCELLED_AT);
	}

	@Test
	@DisplayName("종료하지 않은 작업에는 지연 결과 보관 메서드를 사용할 수 없다")
	void rejectsLateResultForRequestedJob() {
		WeatherAssessmentJob job = requested();

		assertThatThrownBy(() -> job.recordCancelledResult("{}", RESULT_FINGERPRINT, CANCELLED_AT)).isInstanceOf(
			IllegalStateException.class);

		assertThat(job.getStatus()).isEqualTo(WeatherAssessmentJob.REQUESTED);
		assertThat(job.hasResult()).isFalse();
	}

	@Test
	@DisplayName("종료 작업에는 일반 결과 완료 메서드를 사용할 수 없다")
	void rejectsNormalCompletionForCancelledJob() {
		WeatherAssessmentJob job = cancelled();

		assertThatThrownBy(() -> job.complete(ResultStatus.CALCULATED, 100L, "{}", RESULT_FINGERPRINT, null,
			CANCELLED_AT.plusMinutes(1))).isInstanceOf(IllegalStateException.class);

		assertThat(job.getAssessmentId()).isNull();
		assertThat(job.hasResult()).isFalse();
		assertThat(job.getStatus()).isEqualTo(WeatherAssessmentJob.CANCELLED);
	}

	@ParameterizedTest(name = "잘못된 관리자 ID={0}")
	@ValueSource(longs = {0L, -1L})
	@DisplayName("유효하지 않은 관리자 ID로 종료할 수 없다")
	void rejectsInvalidAdministratorId(long adminId) {
		WeatherAssessmentJob job = requested();

		assertThatThrownBy(() -> job.cancelByAdmin(adminId, "DB 장애 확인", CANCELLED_AT)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(job.getStatus()).isEqualTo(WeatherAssessmentJob.REQUESTED);
	}

	@ParameterizedTest(name = "잘못된 종료 사유={0}")
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\t\n"})
	@DisplayName("종료 사유가 없거나 공백이면 종료하지 않는다")
	void rejectsMissingReason(String reason) {
		WeatherAssessmentJob job = requested();

		assertThatThrownBy(() -> job.cancelByAdmin(ADMIN_ID, reason, CANCELLED_AT)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(job.getStatus()).isEqualTo(WeatherAssessmentJob.REQUESTED);
	}

	@Test
	@DisplayName("종료 사유가 500자를 넘으면 종료하지 않는다")
	void rejectsTooLongReason() {
		WeatherAssessmentJob job = requested();

		assertThatThrownBy(() -> job.cancelByAdmin(ADMIN_ID, "가".repeat(501), CANCELLED_AT)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(job.getStatus()).isEqualTo(WeatherAssessmentJob.REQUESTED);
	}

	@Test
	@DisplayName("시계가 뒤로 조정돼도 종료 시각은 요청 시각보다 빠르지 않다")
	void clampsCancellationTimeToRequestedTime() {
		WeatherAssessmentJob job = requested();

		job.cancelByAdmin(ADMIN_ID, "DB 장애 확인", REQUESTED_AT.minusMinutes(1));

		assertThat(job.getCancelledAt()).isEqualTo(REQUESTED_AT);
		assertThat(job.getCompletedAt()).isEqualTo(REQUESTED_AT);
	}

	@Test
	@DisplayName("시계가 뒤로 조정돼도 지연 결과 수신 시각은 종료 시각보다 빠르지 않다")
	void clampsLateResultTimeToCancellationTime() {
		WeatherAssessmentJob job = cancelled();

		job.recordCancelledResult("{}", RESULT_FINGERPRINT, CANCELLED_AT.minusMinutes(1));

		assertThat(job.getResultReceivedAt()).isEqualTo(CANCELLED_AT);
		assertThat(job.getCompletedAt()).isEqualTo(CANCELLED_AT);
	}

	private WeatherAssessmentJob requested() {
		return WeatherAssessmentJob.requested(123L, REQUEST_ID, "FrozenECOD_training_frozen_v1", TargetIndex.R1, "{}",
			REQUEST_FINGERPRINT, REQUESTED_AT);
	}

	private WeatherAssessmentJob cancelled() {
		WeatherAssessmentJob job = requested();

		job.cancelByAdmin(ADMIN_ID, "DB 장애 확인", CANCELLED_AT);

		return job;
	}
}