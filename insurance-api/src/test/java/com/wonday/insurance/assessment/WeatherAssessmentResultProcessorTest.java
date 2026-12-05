package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.insurance.assessment.WeatherAssessmentResult.ModelReference;
import com.wonday.insurance.assessment.WeatherAssessmentResult.ResultStatus;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;
import com.wonday.insurance.assessment.WeatherAssessmentResultProcessor.ProcessingOutcome;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/* kwp6zgnrsh */
@DisplayName("기상 계산 결과 처리기 단위 테스트")
class WeatherAssessmentResultProcessorTest {

	private static final String REQUEST_ID = "abcdef01-2345-4678-9abc-0123456789ab";

	private static final String MODEL_VERSION = "FrozenECOD_training_frozen_v1";

	private static final LocalDateTime NOW_UTC = LocalDateTime.of(2026, 12, 5, 9, 0);

	private WeatherAssessmentJobRepository jobs;
	private WeatherRiskAssessmentRepository assessments;
	private WeatherAssessmentClaimReader claimReader;
	private WeatherAssessmentResultValidator validator;
	private EntityManager entityManager;

	private WeatherAssessmentJson json;
	private WeatherAssessmentResultProcessor processor;

	@BeforeEach
	void setUp() {
		jobs = mock(WeatherAssessmentJobRepository.class);
		assessments = mock(WeatherRiskAssessmentRepository.class);
		claimReader = mock(WeatherAssessmentClaimReader.class);
		validator = mock(WeatherAssessmentResultValidator.class);
		entityManager = mock(EntityManager.class);

		ObjectMapper objectMapper = JsonMapper.builder().build();
		json = new WeatherAssessmentJson(objectMapper);

		Clock clock = Clock.fixed(Instant.parse("2026-12-05T09:00:00Z"), ZoneOffset.UTC);

		processor = new WeatherAssessmentResultProcessor(jobs, assessments, claimReader, validator, json, objectMapper,
			entityManager, clock);
	}

	@ParameterizedTest(name = "대상 지수={0}")
	@EnumSource(TargetIndex.class)
	@DisplayName("정상 결과는 다음 평가 차수로 저장하고 작업을 완료한다")
	void applyCalculatedResult(TargetIndex target) {
		WeatherAssessmentJob job = job(target);
		ReceivedWeatherAssessmentResult received = received(target, ResultStatus.CALCULATED, "75");

		arrange(job, source("REVIEWING", "486803A001"));

		when(assessments.findLatestRevisionNo(123L)).thenReturn(3);

		stubSuccessfulSave();

		ProcessingOutcome outcome = processor.process(received);

		assertThat(outcome).isEqualTo(ProcessingOutcome.APPLIED);

		ArgumentCaptor<WeatherRiskAssessment> captor = ArgumentCaptor.forClass(WeatherRiskAssessment.class);

		verify(assessments).saveAndFlush(captor.capture());

		WeatherRiskAssessment saved = captor.getValue();

		assertThat(saved.getClaimCaseId()).isEqualTo(123L);
		assertThat(saved.getRevisionNo()).isEqualTo(4);
		assertThat(saved.getWorkEventId()).isEqualTo(500L);
		assertThat(saved.getStationId()).isEqualTo(600L);

		LocalDateTime expectedStart =
			target == TargetIndex.R1 ? LocalDateTime.of(2026, 12, 3, 23, 0) : LocalDateTime.of(2026, 12, 4, 23, 10);

		assertThat(saved.getWindowStartAt()).isEqualTo(expectedStart);

		assertThat(saved.getWindowEndAt()).isEqualTo(LocalDateTime.of(2026, 12, 5, 8, 0));

		assertThat(saved.getWeatherFeaturesJson()).isEqualTo(job.getRequestPayloadJson());

		assertThat(saved.getIndexResultsJson()).isEqualTo(received.payload());

		assertThat(saved.getRuleVersion()).isEqualTo("threshold-v1");
		assertThat(saved.getCalculatedAmount()).isNull();
		assertThat(saved.getAppliedRatesJson()).isNull();
		assertThat(saved.getCalculatedAt()).isEqualTo(NOW_UTC);

		assertThat(job.getStatus()).isEqualTo("CALCULATED");
		assertThat(job.getAssessmentId()).isEqualTo(700L);

		assertThat(job.getResultFingerprint()).isEqualTo(received.fingerprint());

		assertThat(job.getCompletedAt()).isEqualTo(NOW_UTC);

		InOrder order = inOrder(jobs, claimReader, entityManager, validator, assessments);

		order.verify(jobs).findByRequestId(REQUEST_ID);
		order.verify(claimReader).lockAndReadForResult(123L);
		order.verify(jobs).findWithLockById(10L);
		order.verify(entityManager).refresh(job, LockModeType.PESSIMISTIC_WRITE);
		order.verify(validator).validate(job, received);
		order.verify(assessments).saveAndFlush(any(WeatherRiskAssessment.class));
		order.verify(jobs).flush();
	}

	@Test
	@DisplayName("동일 결과가 다시 도착하면 평가를 추가하지 않는다")
	void ignoreIdenticalDuplicate() {
		WeatherAssessmentJob job = job(TargetIndex.R1);
		ReceivedWeatherAssessmentResult received = received(TargetIndex.R1, ResultStatus.CALCULATED, "75");

		job.complete(ResultStatus.CALCULATED, 700L, received.payload(), received.fingerprint(), null, NOW_UTC);

		arrange(job, source("REVIEWING", "486803A001"));

		ProcessingOutcome outcome = processor.process(received);

		assertThat(outcome).isEqualTo(ProcessingOutcome.DUPLICATE);
		assertThat(job.getAssessmentId()).isEqualTo(700L);

		verifyNoInteractions(assessments);
		verify(jobs, never()).flush();
	}

	@Test
	@DisplayName("같은 요청에 다른 결과가 도착하면 기존 결과를 유지하고 거절한다")
	void rejectConflictingDuplicate() {
		WeatherAssessmentJob job = job(TargetIndex.R1);

		ReceivedWeatherAssessmentResult original = received(TargetIndex.R1, ResultStatus.CALCULATED, "75");

		ReceivedWeatherAssessmentResult changed = received(TargetIndex.R1, ResultStatus.CALCULATED, "80");

		job.complete(ResultStatus.CALCULATED, 700L, original.payload(), original.fingerprint(), null, NOW_UTC);

		arrange(job, source("REVIEWING", "486803A001"));

		assertThatThrownBy(() -> processor.process(changed)).isInstanceOfSatisfying(
			WeatherAssessmentResultException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo("ASSESSMENT_RESULT_CONFLICT"));

		assertThat(job.getResultFingerprint()).isEqualTo(original.fingerprint());

		assertThat(job.getAssessmentId()).isEqualTo(700L);

		verifyNoInteractions(assessments);
		verify(jobs, never()).flush();
	}

	@ParameterizedTest(name = "청구 상태={0}")
	@ValueSource(strings = {"APPROVED", "REJECTED"})
	@DisplayName("종료된 청구는 원본 결과만 보관하고 평가를 추가하지 않는다")
	void ignoreResultForClosedClaim(String claimStatus) {
		WeatherAssessmentJob job = job(TargetIndex.R1);
		ReceivedWeatherAssessmentResult received = received(TargetIndex.R1, ResultStatus.CALCULATED, "75");

		arrange(job, source(claimStatus, "486803A001"));

		ProcessingOutcome outcome = processor.process(received);

		assertThat(outcome).isEqualTo(ProcessingOutcome.IGNORED);
		assertThat(job.getStatus()).isEqualTo("REJECTED");

		assertThat(job.getErrorCode()).isEqualTo("CLAIM_NO_LONGER_REVIEWABLE");

		assertThat(job.getResultPayloadJson()).isEqualTo(received.payload());

		assertThat(job.getAssessmentId()).isNull();

		verifyNoInteractions(assessments);
		verify(jobs).flush();
	}

	@Test
	@DisplayName("보류 중인 청구에도 정상 계산 결과를 저장할 수 있다")
	void applyResultForOnHoldClaim() {
		WeatherAssessmentJob job = job(TargetIndex.R1);

		arrange(job, source("ON_HOLD", "486803A001"));
		stubSuccessfulSave();

		ProcessingOutcome outcome = processor.process(received(TargetIndex.R1, ResultStatus.CALCULATED, "75"));

		assertThat(outcome).isEqualTo(ProcessingOutcome.APPLIED);
		assertThat(job.getStatus()).isEqualTo("CALCULATED");
	}

	@Test
	@DisplayName("더 최신 요청이 있으면 이전 요청 결과는 평가로 반영하지 않는다")
	void ignoreSupersededRequest() {
		WeatherAssessmentJob job = job(TargetIndex.R1);
		WeatherAssessmentJob latest = mock(WeatherAssessmentJob.class);

		when(latest.getId()).thenReturn(11L);

		arrange(job, source("REVIEWING", "486803A001"));

		when(jobs.findFirstByClaimCaseIdAndRequestIdIsNotNullOrderByIdDesc(123L)).thenReturn(Optional.of(latest));

		ProcessingOutcome outcome = processor.process(received(TargetIndex.R1, ResultStatus.CALCULATED, "75"));

		assertThat(outcome).isEqualTo(ProcessingOutcome.IGNORED);

		assertThat(job.getErrorCode()).isEqualTo("ASSESSMENT_REQUEST_SUPERSEDED");

		assertThat(job.getAssessmentId()).isNull();

		verifyNoInteractions(assessments);
	}

	@Test
	@DisplayName("현재 관측소가 요청 당시와 다르면 평가로 반영하지 않는다")
	void ignoreChangedStation() {
		WeatherAssessmentJob job = job(TargetIndex.R1);

		arrange(job, source("REVIEWING", "OTHER001"));

		ProcessingOutcome outcome = processor.process(received(TargetIndex.R1, ResultStatus.CALCULATED, "75"));

		assertThat(outcome).isEqualTo(ProcessingOutcome.IGNORED);

		assertThat(job.getErrorCode()).isEqualTo("ASSESSMENT_SOURCE_CHANGED");

		verifyNoInteractions(assessments);
	}

	@ParameterizedTest(name = "결과 상태={0}")
	@EnumSource(value = ResultStatus.class, names = {"PENDING", "REJECTED", "FAILED"})
	@DisplayName("미계산 결과는 평가 없이 작업 결과만 기록한다")
	void recordNonCalculatedResult(ResultStatus status) {
		WeatherAssessmentJob job = job(TargetIndex.R1);

		arrange(job, source("REVIEWING", "486803A001"));

		ReceivedWeatherAssessmentResult received = received(TargetIndex.R1, status, "75");

		ProcessingOutcome outcome = processor.process(received);

		assertThat(outcome).isEqualTo(ProcessingOutcome.RECORDED);
		assertThat(job.getStatus()).isEqualTo(status.name());
		assertThat(job.getAssessmentId()).isNull();

		assertThat(job.getErrorCode()).isEqualTo("INSUFFICIENT_WEATHER");

		assertThat(job.getResultFingerprint()).isEqualTo(received.fingerprint());

		verifyNoInteractions(assessments);
		verify(jobs).flush();
	}

	@Test
	@DisplayName("요청에 대응하는 작업이 없으면 결과를 거절한다")
	void rejectUnknownRequest() {
		when(jobs.findByRequestId(REQUEST_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(
			() -> processor.process(received(TargetIndex.R1, ResultStatus.CALCULATED, "75"))).isInstanceOfSatisfying(
			WeatherAssessmentResultException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo("ASSESSMENT_REQUEST_NOT_FOUND"));

		verifyNoInteractions(claimReader, assessments);
	}

	@Test
	@DisplayName("검증 실패는 평가 저장과 작업 완료 전에 전달된다")
	void propagateValidationFailure() {
		WeatherAssessmentJob job = job(TargetIndex.R1);
		ReceivedWeatherAssessmentResult received = received(TargetIndex.R1, ResultStatus.CALCULATED, "75");

		arrange(job, source("REVIEWING", "486803A001"));

		doThrow(new WeatherAssessmentResultException("ASSESSMENT_MODEL_MISMATCH", "모델 버전 불일치")).when(validator)
			.validate(job, received);

		assertThatThrownBy(() -> processor.process(received)).isInstanceOf(WeatherAssessmentResultException.class);

		assertThat(job.getStatus()).isEqualTo("REQUESTED");
		assertThat(job.hasResult()).isFalse();

		verifyNoInteractions(assessments);
		verify(jobs, never()).flush();
	}

	@Test
	@DisplayName("평가 저장 실패는 작업을 완료하지 않고 호출자에게 전달된다")
	void propagateAssessmentSaveFailure() {
		WeatherAssessmentJob job = job(TargetIndex.R1);

		arrange(job, source("REVIEWING", "486803A001"));

		when(assessments.saveAndFlush(any(WeatherRiskAssessment.class))).thenThrow(
			new DataAccessResourceFailureException("테스트용 DB 저장 실패"));

		assertThatThrownBy(
			() -> processor.process(received(TargetIndex.R1, ResultStatus.CALCULATED, "75"))).isInstanceOf(
			DataAccessResourceFailureException.class);

		assertThat(job.getStatus()).isEqualTo("REQUESTED");
		assertThat(job.hasResult()).isFalse();
		assertThat(job.getAssessmentId()).isNull();

		verify(jobs, never()).flush();
	}

	private void arrange(WeatherAssessmentJob job, WeatherAssessmentClaimSource source) {
		when(jobs.findByRequestId(REQUEST_ID)).thenReturn(Optional.of(job));

		when(claimReader.lockAndReadForResult(123L)).thenReturn(source);

		when(jobs.findWithLockById(10L)).thenReturn(Optional.of(job));

		when(jobs.findFirstByClaimCaseIdAndRequestIdIsNotNullOrderByIdDesc(123L)).thenReturn(Optional.of(job));
	}

	private void stubSuccessfulSave() {
		when(assessments.saveAndFlush(any(WeatherRiskAssessment.class))).thenAnswer(invocation -> {
			WeatherRiskAssessment assessment = invocation.getArgument(0);

			ReflectionTestUtils.setField(assessment, "id", 700L);

			return assessment;
		});
	}

	private WeatherAssessmentJob job(TargetIndex target) {
		String reason = target == TargetIndex.R1 ? "RAIN" : "HEAT";

		String payload = """
			{
			  "schema_version": "weather-score.v1",
			  "request_id": "%s",
			  "claim_case_id": 123,
			  "station_code": "486803A001",
			  "cancellation_reason": "%s",
			  "work": {
			    "work_date": "2026-12-05",
			    "work_start": "08:00",
			    "work_end": "17:00",
			    "timezone": "Asia/Seoul",
			    "work_group_id": "OPEN_FIELD_HARVEST"
			  },
			  "observations": [],
			  "official_daily_rainfall": []
			}
			""".formatted(REQUEST_ID, reason);

		WeatherAssessmentJob job = WeatherAssessmentJob.requested(123L, REQUEST_ID, MODEL_VERSION, target, payload,
			json.fingerprint(payload), NOW_UTC.minusHours(1));

		ReflectionTestUtils.setField(job, "id", 10L);

		return job;
	}

	private WeatherAssessmentClaimSource source(String claimStatus, String stationCode) {
		return new WeatherAssessmentClaimSource(123L, 200L, 300L, 400L, 500L, claimStatus, "CANCELLED", "WEATHER",
			NOW_UTC.minusHours(2), "{}", "{}", 600L, "RDA", stationCode);
	}

	private ReceivedWeatherAssessmentResult received(TargetIndex target, ResultStatus status, String score) {
		boolean calculated = status == ResultStatus.CALCULATED;

		// Validator 자체는 별도 단위 테스트에서 검증한다.
		WeatherAssessmentResult result = new WeatherAssessmentResult(REQUEST_ID, 123L, target,
			calculated ? new BigDecimal(score) : null, status, calculated ? null : "INSUFFICIENT_WEATHER", null,
			JsonMapper.builder().build().createObjectNode(),
			new ModelReference(MODEL_VERSION, "a".repeat(64), "b".repeat(64), "threshold-v1", "decision-v1"));

		String payload = json.encode(result);

		return new ReceivedWeatherAssessmentResult(result, JsonMapper.builder().build().readTree(payload), payload,
			json.fingerprint(payload));
	}
}