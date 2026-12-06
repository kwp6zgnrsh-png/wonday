package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.assessment.WeatherAssessmentRequest.OfficialDailyRainfall;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;
import com.wonday.insurance.weather.WeatherDailyRainfall;
import com.wonday.insurance.weather.WeatherDailyRainfallRepository;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("공식 일강수량 계산 입력 조회 단위 테스트")
class WeatherDailyRainfallReaderTest {

	private static final long STATION_ID = 1L;
	private static final String STATION_CODE = "486803A001";

	private static final LocalDate WORK_DATE = LocalDate.of(2026, 7, 8);

	private static final LocalDate PREVIOUS_DATE = LocalDate.of(2026, 7, 7);

	@Mock
	private WeatherDailyRainfallRepository rainfalls;

	private WeatherDailyRainfallReader reader;

	@BeforeEach
	void setUp() {
		reader = new WeatherDailyRainfallReader(rainfalls);
	}

	@ParameterizedTest(name = "공식 일강수량={0}mm")
	@ValueSource(strings = {"0", "12.345"})
	@DisplayName("R1은 같은 관측소의 전날 공식 일강수량을 VALID 입력으로 반환한다")
	void readsPreviousDayRainfallForR1(String amount) {
		WeatherDailyRainfall stored = rainfall(amount);

		when(rainfalls.findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(STATION_ID,
			PREVIOUS_DATE, WeatherDailyRainfall.NORMALIZATION_VERSION)).thenReturn(Optional.of(stored));

		List<OfficialDailyRainfall> result = reader.read(STATION_ID, STATION_CODE, WORK_DATE, TargetIndex.R1);

		assertThat(result).hasSize(1);

		OfficialDailyRainfall input = result.getFirst();

		assertThat(input.stationCode()).isEqualTo(STATION_CODE);
		assertThat(input.observationDate()).isEqualTo(PREVIOUS_DATE);
		assertThat(input.dailyRainMm()).isEqualByComparingTo(amount);
		assertThat(input.dataStatus()).isEqualTo("VALID");

		verify(rainfalls).findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(STATION_ID,
			PREVIOUS_DATE, WeatherDailyRainfall.NORMALIZATION_VERSION);

		verifyNoMoreInteractions(rainfalls);
	}

	@Test
	@DisplayName("전날 공식 자료가 없으면 0mm를 만들지 않고 빈 목록을 반환한다")
	void returnsEmptyWhenOfficialDataIsMissing() {
		when(rainfalls.findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(STATION_ID,
			PREVIOUS_DATE, WeatherDailyRainfall.NORMALIZATION_VERSION)).thenReturn(Optional.empty());

		List<OfficialDailyRainfall> result = reader.read(STATION_ID, STATION_CODE, WORK_DATE, TargetIndex.R1);

		assertThat(result).isEmpty();
	}

	@Test
	@DisplayName("R2는 일강수량을 조회하지 않고 빈 목록을 반환한다")
	void doesNotQueryRainfallForR2() {
		List<OfficialDailyRainfall> result = reader.read(STATION_ID, STATION_CODE, WORK_DATE, TargetIndex.R2);

		assertThat(result).isEmpty();
		verifyNoInteractions(rainfalls);
	}

	@Test
	@DisplayName("연도가 바뀌는 작업일도 전년도 마지막 날을 조회한다")
	void readsPreviousDateAcrossYearBoundary() {
		LocalDate workDate = LocalDate.of(2027, 1, 1);
		LocalDate observationDate = LocalDate.of(2026, 12, 31);

		when(rainfalls.findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(STATION_ID,
			observationDate, WeatherDailyRainfall.NORMALIZATION_VERSION)).thenReturn(Optional.empty());

		List<OfficialDailyRainfall> result = reader.read(STATION_ID, STATION_CODE, workDate, TargetIndex.R1);

		assertThat(result).isEmpty();

		verify(rainfalls).findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(STATION_ID,
			observationDate, WeatherDailyRainfall.NORMALIZATION_VERSION);
	}

	@ParameterizedTest(name = "잘못된 관측소 ID={0}")
	@ValueSource(longs = {0L, -1L})
	@DisplayName("유효하지 않은 관측소 ID는 조회 전에 거절한다")
	void rejectsInvalidStationId(long stationId) {
		assertThatThrownBy(() -> reader.read(stationId, STATION_CODE, WORK_DATE, TargetIndex.R1)).isInstanceOf(
			IllegalArgumentException.class);

		verifyNoInteractions(rainfalls);
	}

	@ParameterizedTest(name = "잘못된 관측소 코드={0}")
	@NullAndEmptySource
	@ValueSource(strings = {" ", "486803A00", "486803A0011", "486803a001", "486803A00!"})
	@DisplayName("유효하지 않은 관측소 코드는 조회 전에 거절한다")
	void rejectsInvalidStationCode(String stationCode) {
		assertThatThrownBy(() -> reader.read(STATION_ID, stationCode, WORK_DATE, TargetIndex.R1)).isInstanceOf(
			IllegalArgumentException.class);

		verifyNoInteractions(rainfalls);
	}

	@Test
	@DisplayName("작업일이나 계산 지수가 없으면 조회 전에 거절한다")
	void rejectsMissingRequiredInput() {
		assertThatThrownBy(() -> reader.read(STATION_ID, STATION_CODE, null, TargetIndex.R1)).isInstanceOf(
			NullPointerException.class);

		assertThatThrownBy(() -> reader.read(STATION_ID, STATION_CODE, WORK_DATE, null)).isInstanceOf(
			NullPointerException.class);

		verifyNoInteractions(rainfalls);
	}

	private WeatherDailyRainfall rainfall(String amount) {
		return WeatherDailyRainfall.collected(STATION_ID, PREVIOUS_DATE, new BigDecimal(amount), "a".repeat(64),
			"[\"<response>test</response>\"]", LocalDateTime.of(2026, 7, 8, 0, 0));
	}
}