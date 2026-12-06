package com.wonday.insurance.weather;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "weather_daily_rainfall")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WeatherDailyRainfall {

	public static final String NORMALIZATION_VERSION = "rda-daily-rain-v1";

	private static final BigDecimal MAX_RAINFALL = new BigDecimal("999999999.999");

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "station_id", nullable = false)
	private long stationId;

	@Column(name = "observation_date", nullable = false)
	private LocalDate observationDate;

	@Column(name = "daily_rain_mm", nullable = false, precision = 12, scale = 3)
	private BigDecimal dailyRainMm;

	@Column(name = "payload_sha256", nullable = false, length = 64)
	private String payloadSha256;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "payload_pages_json", nullable = false, columnDefinition = "json")
	private String payloadPagesJson;

	@Column(name = "normalization_version", nullable = false, length = 32)
	private String normalizationVersion;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "collected_at", nullable = false)
	private LocalDateTime collectedAt;

	public static WeatherDailyRainfall collected(long stationId, LocalDate observationDate, BigDecimal dailyRainMm,
		String payloadSha256, String payloadPagesJson, LocalDateTime collectedAtUtc) {
		if (stationId <= 0) {
			throw new IllegalArgumentException("유효한 관측소 ID가 필요합니다.");
		}

		Objects.requireNonNull(observationDate, "관측일이 필요합니다.");
		Objects.requireNonNull(dailyRainMm, "일강수량이 필요합니다.");
		Objects.requireNonNull(collectedAtUtc, "수집 시각이 필요합니다.");

		if (dailyRainMm.signum() < 0 || dailyRainMm.compareTo(MAX_RAINFALL) > 0) {
			throw new IllegalArgumentException("저장 가능한 일강수량 범위를 벗어났습니다.");
		}

		BigDecimal normalizedRainfall;

		try {
			// 소수 자릿수를 맞추되 실제 값을 반올림하지 않는다.
			normalizedRainfall = dailyRainMm.setScale(3, RoundingMode.UNNECESSARY);
		} catch (ArithmeticException exception) {
			throw new IllegalArgumentException("일강수량은 소수점 이하 세 자리까지 저장할 수 있습니다.", exception);
		}

		if (payloadSha256 == null || !payloadSha256.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("유효한 원본 SHA-256이 필요합니다.");
		}

		if (payloadPagesJson == null || payloadPagesJson.isBlank()) {
			throw new IllegalArgumentException("일강수량 응답 원본이 필요합니다.");
		}

		WeatherDailyRainfall rainfall = new WeatherDailyRainfall();

		rainfall.stationId = stationId;
		rainfall.observationDate = observationDate;
		rainfall.dailyRainMm = normalizedRainfall;
		rainfall.payloadSha256 = payloadSha256;
		rainfall.payloadPagesJson = payloadPagesJson;
		rainfall.normalizationVersion = NORMALIZATION_VERSION;
		rainfall.collectedAt = collectedAtUtc.truncatedTo(ChronoUnit.MICROS);

		return rainfall;
	}
}
