package com.wonday.insurance.weather;

import com.wonday.insurance.assessment.WeatherAssessmentRequestException;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


/* kwp6zgnrsh */
@Tag("integration")
@DataJpaTest(properties = {"insurance.assessment.enabled=false", "spring.jpa.hibernate.ddl-auto=validate"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({WeatherDailyRainfallStore.class, WeatherDailyRainfallStoreIntegrationTest.TestConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("공식 일강수량 저장 MySQL 통합 테스트")
class WeatherDailyRainfallStoreIntegrationTest {

	private static final Instant NOW = Instant.parse("2026-12-05T09:00:00Z");

	private static final LocalDate OBSERVATION_DATE = LocalDate.of(2026, 7, 7);

	private static final String HASH_A = "a".repeat(64);
	private static final String HASH_B = "b".repeat(64);

	private static final String PAYLOAD_A = "[\"<response>original</response>\"]";

	private static final String PAYLOAD_B = "[\"<response>corrected</response>\"]";

	@Autowired
	private WeatherDailyRainfallStore store;

	@Autowired
	private WeatherDailyRainfallRepository rainfalls;

	@Autowired
	private JdbcTemplate jdbc;

	private long stationId;
	private String stationCode;

	@BeforeEach
	void setUp() {
		stationCode = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(java.util.Locale.ROOT);

		jdbc.update("""
			insert into weather_station (
			    provider,
			    station_code,
			    name,
			    latitude,
			    longitude,
			    enabled
			)
			values ('RDA', ?, '일강수량 테스트 관측소', 37.0, 127.0, true)
			""", stationCode);

		stationId = Objects.requireNonNull(jdbc.queryForObject("""
			select id
			from weather_station
			where provider = 'RDA'
			  and station_code = ?
			""", Long.class, stationCode));
	}

	@Test
	@DisplayName("공식 0mm와 원본 및 UTC 수집 시각을 저장한다")
	void savesZeroWithOriginalAndUtcTimestamp() {
		WeatherDailyRainfall saved = save("0", HASH_A, PAYLOAD_A);

		assertThat(saved.getId()).isNotNull();
		assertThat(count()).isEqualTo(1);

		WeatherDailyRainfall stored = rainfalls.findById(saved.getId()).orElseThrow();

		assertThat(stored.getStationId()).isEqualTo(stationId);
		assertThat(stored.getObservationDate()).isEqualTo(OBSERVATION_DATE);
		assertThat(stored.getDailyRainMm()).isEqualByComparingTo("0");
		assertThat(stored.getPayloadSha256()).isEqualTo(HASH_A);
		assertThat(stored.getNormalizationVersion()).isEqualTo(WeatherDailyRainfall.NORMALIZATION_VERSION);

		String original = jdbc.queryForObject("""
			select json_unquote(
			    json_extract(payload_pages_json, '$[0]')
			)
			from weather_daily_rainfall
			where id = ?
			""", String.class, saved.getId());

		assertThat(original).isEqualTo("<response>original</response>");

		LocalDateTime collectedAt = jdbc.queryForObject("""
			select collected_at
			from weather_daily_rainfall
			where id = ?
			""", (resultSet, rowNumber) -> resultSet.getObject(1, LocalDateTime.class), saved.getId());

		assertThat(collectedAt).isEqualTo(LocalDateTime.of(2026, 12, 5, 9, 0));
	}

	@Test
	@DisplayName("같은 원본을 다시 저장하면 기존 행을 반환한다")
	void reusesExistingSource() {
		WeatherDailyRainfall first = save("0", HASH_A, PAYLOAD_A);

		WeatherDailyRainfall second = save("0.000", HASH_A, PAYLOAD_A);

		assertThat(second.getId()).isEqualTo(first.getId());
		assertThat(count()).isEqualTo(1);
	}

	@Test
	@DisplayName("공식 자료가 정정되면 이전 원본을 보존하고 새 행을 저장한다")
	void preservesPreviousSourceWhenCorrected() {
		WeatherDailyRainfall first = save("0", HASH_A, PAYLOAD_A);

		WeatherDailyRainfall corrected = save("12.345", HASH_B, PAYLOAD_B);

		assertThat(corrected.getId()).isNotEqualTo(first.getId());
		assertThat(count()).isEqualTo(2);

		WeatherDailyRainfall previous = rainfalls.findById(first.getId()).orElseThrow();

		assertThat(previous.getDailyRainMm()).isEqualByComparingTo("0");
		assertThat(previous.getPayloadSha256()).isEqualTo(HASH_A);

		WeatherDailyRainfall latest = rainfalls.findFirstByStationIdAndObservationDateAndNormalizationVersionOrderByIdDesc(
			stationId, OBSERVATION_DATE, WeatherDailyRainfall.NORMALIZATION_VERSION).orElseThrow();

		assertThat(latest.getId()).isEqualTo(corrected.getId());
		assertThat(latest.getDailyRainMm()).isEqualByComparingTo("12.345");
	}

	@Test
	@DisplayName("같은 원본과 해석 버전에 다른 강수량을 저장하면 거절한다")
	void rejectsConflictingInterpretation() {
		WeatherDailyRainfall first = save("0", HASH_A, PAYLOAD_A);

		assertThatThrownBy(() -> save("1", HASH_A, PAYLOAD_A)).isInstanceOf(IllegalStateException.class)
			.hasMessage("같은 원본과 해석 버전의 일강수량이 서로 다릅니다.");

		assertThat(count()).isEqualTo(1);

		WeatherDailyRainfall unchanged = rainfalls.findById(first.getId()).orElseThrow();

		assertThat(unchanged.getDailyRainMm()).isEqualByComparingTo("0");
	}

	@ParameterizedTest(name = "거절 조건={0}")
	@ValueSource(strings = {"관측소 코드 불일치", "비활성 관측소", "다른 제공기관"})
	@DisplayName("요청과 일치하는 활성 농진청 관측소가 없으면 저장하지 않는다")
	void rejectsUnavailableStation(String scenario) {
		String requestedCode = stationCode;

		switch (scenario) {
			case "관측소 코드 불일치" -> requestedCode = stationCode.equals("0000000000") ? "1111111111" : "0000000000";

			case "비활성 관측소" -> jdbc.update("update weather_station set enabled = false where id = ?", stationId);

			case "다른 제공기관" -> jdbc.update("update weather_station set provider = 'OTHER' where id = ?", stationId);

			default -> throw new IllegalArgumentException(scenario);
		}

		String finalRequestedCode = requestedCode;

		assertThatThrownBy(() -> store.save(stationId, finalRequestedCode, OBSERVATION_DATE, BigDecimal.ZERO, HASH_A,
			PAYLOAD_A)).isInstanceOf(WeatherAssessmentRequestException.class)
			.hasMessage("일강수량을 저장할 활성 농진청 관측소를 확인할 수 없습니다.");

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("같은 원본을 동시에 저장해도 한 행만 생성한다")
	void concurrentSameSourceCreatesOneRow() throws Exception {
		List<Long> ids = saveConcurrently("0", HASH_A, PAYLOAD_A, "0", HASH_A, PAYLOAD_A);

		assertThat(ids.get(0)).isEqualTo(ids.get(1));
		assertThat(count()).isEqualTo(1);
	}

	@Test
	@DisplayName("서로 다른 원본을 동시에 저장하면 두 원본을 모두 보존한다")
	void concurrentDifferentSourcesPreserveBothRows() throws Exception {
		List<Long> ids = saveConcurrently("0", HASH_A, PAYLOAD_A, "12.345", HASH_B, PAYLOAD_B);

		assertThat(ids.get(0)).isNotEqualTo(ids.get(1));
		assertThat(count()).isEqualTo(2);

		WeatherDailyRainfall first = rainfalls.findById(ids.get(0)).orElseThrow();

		WeatherDailyRainfall second = rainfalls.findById(ids.get(1)).orElseThrow();

		assertThat(first.getDailyRainMm()).isEqualByComparingTo("0");
		assertThat(second.getDailyRainMm()).isEqualByComparingTo("12.345");
	}

	private List<Long> saveConcurrently(String firstAmount, String firstHash, String firstPayload, String secondAmount,
		String secondHash, String secondPayload) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);

		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try {
			Future<Long> first = executor.submit(() -> {
				ready.countDown();
				awaitStart(start);

				return Objects.requireNonNull(save(firstAmount, firstHash, firstPayload).getId());
			});

			Future<Long> second = executor.submit(() -> {
				ready.countDown();
				awaitStart(start);

				return Objects.requireNonNull(save(secondAmount, secondHash, secondPayload).getId());
			});

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();

			start.countDown();

			return List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
		} finally {
			start.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	private void awaitStart(CountDownLatch start) throws InterruptedException {
		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 저장 시작 신호를 받지 못했습니다.");
		}
	}

	private WeatherDailyRainfall save(String amount, String hash, String payload) {
		return store.save(stationId, stationCode, OBSERVATION_DATE, new BigDecimal(amount), hash, payload);
	}

	private long count() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from weather_daily_rainfall
			where station_id = ?
			  and observation_date = ?
			""", Long.class, stationId, OBSERVATION_DATE));
	}

	/* kwp6zgnrsh */
	@TestConfiguration(proxyBeanMethods = false)
	static class TestConfig {

		@Bean
		Clock clock() {
			return Clock.fixed(NOW, ZoneOffset.UTC);
		}
	}
}