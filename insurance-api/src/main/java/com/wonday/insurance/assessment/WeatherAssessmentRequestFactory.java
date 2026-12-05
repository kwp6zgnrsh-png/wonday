package com.wonday.insurance.assessment;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.assessment.WeatherAssessmentRequest.CancellationReason;
import com.wonday.insurance.assessment.WeatherAssessmentRequest.Observation;
import com.wonday.insurance.assessment.WeatherAssessmentRequest.Work;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;
import com.wonday.insurance.work.WorkGroupId;
import com.wonday.insurance.assessment.WeatherAssessmentRequest.OfficialDailyRainfall;

import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@Component
@RequiredArgsConstructor
class WeatherAssessmentRequestFactory {

	private static final ZoneOffset KST = ZoneOffset.ofHours(9);

	private final ObjectMapper objectMapper;
	private final Validator validator;
	private final WeatherAssessmentObservationReader observationReader;
	private final WeatherDailyRainfallReader dailyRainfallReader;

	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public WeatherAssessmentRequest build(WeatherAssessmentClaimSource source, String requestId) {
		Objects.requireNonNull(source, "청구 원본이 필요합니다.");

		String normalizedRequestId = normalizeRequestId(requestId);

		JsonNode work = readObject(source.workSnapshot());
		JsonNode event = readObject(source.sourcePayload());

		validateSourceEvent(source, work, event);

		CancellationReason cancellationReason = cancellationReason(requiredText(event, "weatherReasonCode"));

		TargetIndex targetIndex = cancellationReason == CancellationReason.HEAT ? TargetIndex.R2 : TargetIndex.R1;

		ValidatedWork validatedWork = validateWork(source, work);

		Long stationId = source.stationId();
		String stationCode = source.stationCode();

		if (stationId == null || stationCode == null || !"RDA".equals(source.stationProvider())) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "CLAIM_STATION_REQUIRED",
				"청구의 농진청 관측소를 먼저 선정해야 합니다.");
		}

		List<Observation> observations = observationReader.read(stationId, stationCode, validatedWork.workDate(),
			targetIndex);

		List<OfficialDailyRainfall> officialDailyRainfall = dailyRainfallReader.read(stationId, stationCode,
			validatedWork.workDate(), targetIndex);

		WeatherAssessmentRequest request = new WeatherAssessmentRequest(WeatherAssessmentMessaging.SCHEMA_VERSION,
			normalizedRequestId, source.claimCaseId(), stationCode, cancellationReason,
			new Work(validatedWork.workDate(), "08:00", "17:00", "Asia/Seoul", validatedWork.workGroupId()),
			observations, officialDailyRainfall);

		if (!validator.validate(request).isEmpty()) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "INVALID_ASSESSMENT_INPUT",
				"저장된 자료로 유효한 계산 요청을 구성할 수 없습니다.");
		}

		return request;
	}

	static String normalizeRequestId(String requestId) {
		if (requestId == null) {
			throw invalidRequestId();
		}

		String normalized;

		try {
			normalized = UUID.fromString(requestId).toString();
		} catch (IllegalArgumentException exception) {
			throw invalidRequestId();
		}

		if (!normalized.equalsIgnoreCase(requestId)) {
			throw invalidRequestId();
		}

		return normalized;
	}

	private void validateSourceEvent(WeatherAssessmentClaimSource source, JsonNode work, JsonNode event) {
		if (requiredPositiveLong(work, "assignmentId") != source.assignmentId()
			|| requiredPositiveLong(event, "assignmentId") != source.assignmentId()) {
			throw invalidSource();
		}

		if (!"CANCELLED".equals(source.eventType()) || !"CANCELLED".equals(requiredText(event, "changeType"))
			|| !"WEATHER".equals(source.reasonCode()) || !"WEATHER".equals(requiredText(event, "reasonCode"))) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "UNSUPPORTED_CLAIM_EVENT",
				"기상 사유로 취소된 청구만 계산할 수 있습니다.");
		}

		try {
			LocalDateTime effectiveAt = utcMicros(OffsetDateTime.parse(requiredText(event, "effectiveAt")));

			if (!effectiveAt.equals(source.eventOccurredAt())) {
				throw invalidSource();
			}
		} catch (DateTimeException exception) {
			throw invalidSource();
		}
	}

	private ValidatedWork validateWork(WeatherAssessmentClaimSource source, JsonNode work) {
		try {
			LocalDate workDate = LocalDate.parse(requiredText(work, "agreedWorkDate"));

			OffsetDateTime startAt = OffsetDateTime.parse(requiredText(work, "agreedStartAt"));

			OffsetDateTime endAt = OffsetDateTime.parse(requiredText(work, "agreedEndAt"));

			LocalDateTime confirmedAt = utcMicros(OffsetDateTime.parse(requiredText(work, "confirmedAt")));

			ZoneId agreedZone = ZoneId.of(requiredText(work, "agreedTimeZone"));

			if (!KST.equals(agreedZone.getRules().getOffset(startAt.toInstant())) || !KST.equals(
				agreedZone.getRules().getOffset(endAt.toInstant()))) {
				throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "UNSUPPORTED_WORK_TIMEZONE",
					"현재 모델은 한국시간 기준 약정만 지원합니다.");
			}

			LocalDateTime startKst = startAt.withOffsetSameInstant(KST).toLocalDateTime();

			LocalDateTime endKst = endAt.withOffsetSameInstant(KST).toLocalDateTime();

			if (!startKst.equals(workDate.atTime(8, 0)) || !endKst.equals(workDate.atTime(17, 0))) {
				throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "UNSUPPORTED_WORK_WINDOW",
					"현재 모델은 08:00~17:00 약정만 지원합니다.");
			}

			LocalDateTime startUtc = utcMicros(startAt);
			LocalDateTime earliestCancellation = workDate.minusDays(1)
				.atStartOfDay()
				.atOffset(KST)
				.withOffsetSameInstant(ZoneOffset.UTC)
				.toLocalDateTime();

			if (confirmedAt.isAfter(source.eventOccurredAt()) || confirmedAt.isAfter(startUtc)
				|| source.eventOccurredAt().isBefore(earliestCancellation) || !source.eventOccurredAt()
				.isBefore(startUtc)) {
				throw invalidSource();
			}

			String group = optionalText(work, "agreedWorkGroupId");

			if (group == null) {
				throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "WORK_GROUP_REQUIRED",
					"약정에 확정된 작업군이 필요합니다.");
			}

			WorkGroupId workGroupId = WorkGroupId.valueOf(group);

			return new ValidatedWork(workDate, workGroupId);
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidSource();
		}
	}

	private CancellationReason cancellationReason(String reason) {
		return switch (reason) {
			case "RAIN" -> CancellationReason.RAIN;
			case "WIND" -> CancellationReason.WIND;
			case "HEAT" -> CancellationReason.HEAT;
			default -> throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "UNSUPPORTED_WEATHER_REASON",
				"지원하지 않는 기상 취소 사유입니다.");
		};
	}

	private JsonNode readObject(String payload) {
		if (payload == null || payload.isBlank()) {
			throw invalidSource();
		}

		try {
			JsonNode value = objectMapper.readTree(payload);

			if (value == null || !value.isObject()) {
				throw invalidSource();
			}

			return value;
		} catch (JacksonException exception) {
			throw invalidSource();
		}
	}

	private String requiredText(JsonNode object, String field) {
		String value = optionalText(object, field);

		if (value == null) {
			throw invalidSource();
		}

		return value;
	}

	private String optionalText(JsonNode object, String field) {
		JsonNode value = object.get(field);

		if (value == null || value.isNull()) {
			return null;
		}

		if (!value.isString() || value.asString().isBlank()) {
			throw invalidSource();
		}

		return value.asString();
	}

	private long requiredPositiveLong(JsonNode object, String field) {
		JsonNode value = object.get(field);

		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
			throw invalidSource();
		}

		return value.longValue();
	}

	private LocalDateTime utcMicros(OffsetDateTime value) {
		return value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
	}

	private static WeatherAssessmentRequestException invalidRequestId() {
		return new WeatherAssessmentRequestException(HttpStatus.BAD_REQUEST, "INVALID_ASSESSMENT_REQUEST_ID",
			"계산 요청 ID는 표준 UUID 형식이어야 합니다.");
	}

	private WeatherAssessmentRequestException invalidSource() {
		return new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "INVALID_CLAIM_SOURCE",
			"청구의 약정·취소 원본을 확인할 수 없습니다.");
	}

	private record ValidatedWork(LocalDate workDate, WorkGroupId workGroupId) {
	}
}