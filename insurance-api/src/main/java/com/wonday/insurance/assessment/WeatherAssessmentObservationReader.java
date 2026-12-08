package com.wonday.insurance.assessment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.assessment.WeatherAssessmentRequest.Observation;
import com.wonday.insurance.assessment.WeatherAssessmentResult.TargetIndex;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WeatherAssessmentObservationReader {

	// 자동 계산 요청의 자료 준비 판정도 같은 정규화 버전을 기준으로 한다.
	static final String NORMALIZATION_VERSION = "rda-tenmin-v2";
	private static final ZoneOffset KST = ZoneOffset.ofHours(9);

	private final WeatherAssessmentObservationRepository observations;

	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public List<Observation> read(long stationId, String stationCode, LocalDate workDate, TargetIndex targetIndex) {
		if (stationId <= 0 || stationCode == null || stationCode.isBlank() || workDate == null || targetIndex == null) {
			throw new IllegalArgumentException("관측소·작업일·계산 대상 지수가 필요합니다.");
		}

		List<LocalDate> sourceDates =
			targetIndex == TargetIndex.R1 ? List.of(workDate.minusDays(1), workDate) : List.of(workDate);

		Map<Long, LocalDate> selectedSources = new LinkedHashMap<>();

		for (LocalDate date : sourceDates) {
			List<Long> candidates = observations.findSuccessfulSourceIds(stationCode, date, NORMALIZATION_VERSION,
				PageRequest.of(0, 1));

			if (!candidates.isEmpty()) {
				selectedSources.put(candidates.getFirst(), date);
			}
		}

		if (selectedSources.isEmpty()) {
			return List.of();
		}

		LocalDateTime localStart =
			targetIndex == TargetIndex.R1 ? workDate.minusDays(1).atTime(8, 0) : workDate.atTime(8, 10);

		LocalDateTime localEnd = workDate.atTime(17, 0);

		List<WeatherAssessmentObservation> rows = observations.findByStationIdAndSourceCollectionIdInAndNormalizationVersionAndObservedAtBetweenOrderByObservedAtAscIdAsc(
			stationId, selectedSources.keySet(), NORMALIZATION_VERSION, toUtc(localStart), toUtc(localEnd));

		Map<LocalDateTime, WeatherAssessmentObservation> selected = new TreeMap<>();

		for (WeatherAssessmentObservation row : rows) {
			validateSource(row, selectedSources);

			WeatherAssessmentObservation existing = selected.get(row.getObservedAt());

			if (existing == null) {
				selected.put(row.getObservedAt(), row);
			} else {
				selected.put(row.getObservedAt(), resolveDuplicate(existing, row, targetIndex));
			}
		}

		return selected.values().stream().map(row -> toObservation(row, targetIndex)).toList();
	}

	private void validateSource(WeatherAssessmentObservation row, Map<Long, LocalDate> selectedSources) {
		Long sourceId = row.getSourceCollectionId();

		LocalDate expectedDate = sourceId == null ? null : selectedSources.get(sourceId);

		LocalDateTime observedAt = row.getObservedAt();

		if (expectedDate == null || !expectedDate.equals(row.getSourceObservationDate()) || observedAt.getSecond() != 0
			|| observedAt.getNano() != 0 || observedAt.getMinute() % 10 != 0) {
			throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "INVALID_WEATHER_OBSERVATION_SOURCE",
				"기상 관측값의 원본 날짜나 관측 시각을 확인할 수 없습니다.");
		}
	}

	private WeatherAssessmentObservation resolveDuplicate(WeatherAssessmentObservation first,
		WeatherAssessmentObservation second, TargetIndex targetIndex) {
		// 이전 날짜의 24:00과 다음 날짜의 00:00은 같은 순간이다.
		// R1 자정 경계에는 이전 날짜 종료 관측을 사용한다.
		// 다음 날짜의 누적강수 초기화 값과 합산하거나 평균내지 않는다.
		if (targetIndex == TargetIndex.R1) {
			if (isPreviousDayEnd(first) && isCurrentDayStart(second)) {
				return first;
			}

			if (isPreviousDayEnd(second) && isCurrentDayStart(first)) {
				return second;
			}
		}

		boolean same = targetIndex == TargetIndex.R1 ?
			sameNumber(first.getWind(), second.getWind()) && sameNumber(first.getRainfall(), second.getRainfall()) :
			sameNumber(first.getTemperature(), second.getTemperature()) && sameNumber(first.getHumidity(),
				second.getHumidity());

		if (same) {
			return first;
		}

		throw new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "WEATHER_OBSERVATION_CONFLICT",
			"동일 시각의 기상 관측값이 서로 다릅니다.");
	}

	private boolean isPreviousDayEnd(WeatherAssessmentObservation row) {
		LocalDateTime local = toKst(row.getObservedAt());

		if (!LocalTime.MIDNIGHT.equals(local.toLocalTime())) {
			return false;
		}

		LocalDate previousDate = local.toLocalDate().minusDays(1);
		String label = row.getSourceObservedAt();

		return previousDate.equals(row.getSourceObservationDate()) && ((previousDate + " 24:00").equals(label) || (
			previousDate + " 24:00:00").equals(label));
	}

	private boolean isCurrentDayStart(WeatherAssessmentObservation row) {
		LocalDateTime local = toKst(row.getObservedAt());

		if (!LocalTime.MIDNIGHT.equals(local.toLocalTime())) {
			return false;
		}

		LocalDate date = local.toLocalDate();
		String label = row.getSourceObservedAt();

		return date.equals(row.getSourceObservationDate()) && ((date + " 00:00").equals(label) || (date
			+ " 00:00:00").equals(label));
	}

	private boolean sameNumber(BigDecimal first, BigDecimal second) {
		if (first == null || second == null) {
			return first == null && second == null;
		}

		return first.compareTo(second) == 0;
	}

	private Observation toObservation(WeatherAssessmentObservation row, TargetIndex targetIndex) {
		return new Observation(row.getObservedAt().atOffset(ZoneOffset.UTC).withOffsetSameInstant(KST),
			targetIndex == TargetIndex.R1 ? row.getWind() : null,
			targetIndex == TargetIndex.R1 ? row.getRainfall() : null,
			targetIndex == TargetIndex.R2 ? row.getTemperature() : null,
			targetIndex == TargetIndex.R2 ? row.getHumidity() : null);
	}

	private LocalDateTime toUtc(LocalDateTime local) {
		return local.atOffset(KST).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
	}

	private LocalDateTime toKst(LocalDateTime utc) {
		return utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KST).toLocalDateTime();
	}
}