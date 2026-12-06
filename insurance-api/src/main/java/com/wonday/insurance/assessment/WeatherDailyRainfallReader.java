package com.wonday.insurance.assessment;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.assessment.WeatherAssessmentRequest.OfficialDailyRainfall;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;
import com.wonday.insurance.weather.WeatherDailyRainfall;
import com.wonday.insurance.weather.WeatherDailyRainfallRepository;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Component
@RequiredArgsConstructor
class WeatherDailyRainfallReader {

	private final WeatherDailyRainfallRepository rainfalls;

	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public List<OfficialDailyRainfall> read(long stationId, String stationCode, LocalDate workDate,
		TargetIndex targetIndex) {
		if (stationId <= 0) {
			throw new IllegalArgumentException("유효한 관측소 ID가 필요합니다.");
		}

		if (stationCode == null || !stationCode.matches("[0-9A-Z]{10}")) {
			throw new IllegalArgumentException("유효한 농진청 관측소 코드가 필요합니다.");
		}

		Objects.requireNonNull(workDate, "작업일이 필요합니다.");
		Objects.requireNonNull(targetIndex, "계산 지수가 필요합니다.");

		// R2는 선행 강수량을 사용하지 않는다.
		if (targetIndex != TargetIndex.R1) {
			return List.of();
		}

		LocalDate observationDate = workDate.minusDays(1);

		Optional<WeatherDailyRainfall> stored = rainfalls.findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(
			stationId, observationDate, WeatherDailyRainfall.NORMALIZATION_VERSION);

		if (stored.isEmpty()) {
			return List.of();
		}

		WeatherDailyRainfall rainfall = stored.get();

		return List.of(new OfficialDailyRainfall(stationCode, observationDate, rainfall.getDailyRainMm(), "VALID"));
	}
}