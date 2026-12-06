package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.assessment.WeatherAssessmentRequest.Observation;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;
import com.wonday.insurance.weather.WeatherDailyRainfall;
import com.wonday.insurance.weather.WeatherDailyRainfallRepository;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("공식 일강수량 Java·Python 입력 계약 테스트")
class WeatherDailyRainfallContractTest {

	private static final long STATION_ID = 1L;
	private static final String STATION_CODE = "486803A001";

	private static final String REQUEST_ID = "11111111-2222-4333-8444-555555555555";

	private static final LocalDate WORK_DATE = LocalDate.of(2026, 7, 15);

	private static final ZoneOffset KST = ZoneOffset.ofHours(9);

	@Mock
	private WeatherAssessmentObservationReader observationReader;

	@Mock
	private WeatherDailyRainfallRepository rainfalls;

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	@DisplayName("실제 Factory로 공식 0mm가 포함된 R1 워커 요청 파일을 생성한다")
	void exportsWorkerRequestWithOfficialZero() throws Exception {
		when(observationReader.read(STATION_ID, STATION_CODE, WORK_DATE, TargetIndex.R1)).thenReturn(observations());

		WeatherDailyRainfall rainfall = WeatherDailyRainfall.collected(STATION_ID, WORK_DATE.minusDays(1),
			BigDecimal.ZERO, "a".repeat(64), "[\"<response>contract-test</response>\"]",
			LocalDateTime.of(2026, 7, 15, 0, 0));

		when(rainfalls.findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(STATION_ID,
			WORK_DATE.minusDays(1), WeatherDailyRainfall.NORMALIZATION_VERSION)).thenReturn(Optional.of(rainfall));

		WeatherDailyRainfallReader dailyReader = new WeatherDailyRainfallReader(rainfalls);

		WeatherAssessmentRequest request;

		try (ValidatorFactory validators = Validation.buildDefaultValidatorFactory()) {
			WeatherAssessmentRequestFactory factory = new WeatherAssessmentRequestFactory(objectMapper,
				validators.getValidator(), observationReader, dailyReader);

			request = factory.build(source(), REQUEST_ID);
		}

		WeatherAssessmentJson json = new WeatherAssessmentJson(objectMapper);

		String payload = json.encode(request);
		JsonNode root = objectMapper.readTree(payload);

		assertThat(root.get("schema_version").asString()).isEqualTo("weather-score.v1");

		assertThat(root.get("station_code").asString()).isEqualTo(STATION_CODE);

		assertThat(root.get("observations").size()).isEqualTo(199);

		assertThat(root.get("observations").get(0).get("date").isString()).isTrue();

		JsonNode daily = root.get("official_daily_rainfall");

		assertThat(daily.isArray()).isTrue();
		assertThat(daily.size()).isEqualTo(1);

		assertThat(daily.get(0).get("station_code").asString()).isEqualTo(STATION_CODE);

		assertThat(daily.get(0).get("observation_date").asString()).isEqualTo("2026-07-14");

		assertThat(daily.get(0).get("daily_rain_mm").decimalValue()).isEqualByComparingTo("0");

		assertThat(daily.get(0).get("data_status").asString()).isEqualTo("VALID");

		Path output = Path.of("build", "contracts", "official-daily-rainfall-r1.json");

		Files.createDirectories(output.getParent());

		Files.writeString(output, payload, StandardCharsets.UTF_8);
	}

	private List<Observation> observations() {
		List<Observation> observations = new ArrayList<>();

		LocalDateTime first = WORK_DATE.minusDays(1).atTime(8, 0);

		// 전날 08:00부터 작업일 17:00까지 10분 간격.
		// 자정의 rn=0도 포함하며, 공식 일강수량이 그 근거를 제공한다.
		for (int index = 0; index < 199; index++) {
			observations.add(
				new Observation(first.plusMinutes(index * 10L).atOffset(KST), BigDecimal.ZERO, BigDecimal.ZERO, null,
					null));
		}

		return List.copyOf(observations);
	}

	private WeatherAssessmentClaimSource source() {
		ObjectNode work = objectMapper.createObjectNode();

		work.put("assignmentId", 100);
		work.put("workerId", 200);
		work.put("confirmedAt", "2026-07-13T09:00:00+09:00");
		work.put("agreedWorkDate", "2026-07-15");
		work.put("agreedTimeZone", "Asia/Seoul");
		work.put("agreedWorkLocation", "Contract test farm");
		work.put("agreedCropCode", "CABBAGE");
		work.put("agreedWorkTypeCode", "HARVEST");
		work.put("agreedWorkGroupId", "OPEN_FIELD_HARVEST");
		work.put("agreedStartAt", "2026-07-15T08:00:00+09:00");
		work.put("agreedEndAt", "2026-07-15T17:00:00+09:00");
		work.putNull("agreedBreakStartAt");
		work.putNull("agreedBreakEndAt");
		work.put("agreedDailyWage", 142300);

		ObjectNode event = objectMapper.createObjectNode();

		event.put("assignmentId", 100);
		event.put("changeType", "CANCELLED");
		event.put("reasonCode", "WEATHER");
		event.put("weatherReasonCode", "RAIN");
		event.put("effectiveAt", "2026-07-15T07:00:00+09:00");

		return new WeatherAssessmentClaimSource(123L, 10L, 200L, 100L, 20L, "REVIEWING", "CANCELLED", "WEATHER",
			LocalDateTime.of(2026, 7, 14, 22, 0), objectMapper.writeValueAsString(work),
			objectMapper.writeValueAsString(event), STATION_ID, "RDA", STATION_CODE);
	}
}