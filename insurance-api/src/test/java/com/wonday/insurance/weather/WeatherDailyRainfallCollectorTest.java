package com.wonday.insurance.weather;

import com.wonday.insurance.assessment.WeatherAssessmentJson;
import com.wonday.insurance.assessment.WeatherAssessmentRequestException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;


import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("공식 일강수량 수집 서비스 단위 테스트")
class WeatherDailyRainfallCollectorTest {

	private static final long STATION_ID = 1L;
	private static final String STATION_CODE = "486803A001";

	private static final LocalDate OBSERVATION_DATE = LocalDate.of(2026, 7, 7);

	private static final String ZERO_RESPONSE = "<response><header><result_Code>200</result_Code></header>"
		+ "<body><page_No>1</page_No><total_Count>1</total_Count>" + "<items><item><stn_Cd>486803A001</stn_Cd>"
		+ "<date>2026-07-07</date><rn>0</rn>" + "</item></items></body></response>";

	// 원본 UTF-8 바이트에 대해 독립적으로 계산한 SHA-256.
	private static final String ZERO_RESPONSE_SHA256 = "a18a494dc00dfaafe18837c20dc74926f459c8f44c296718bc9fc33adf77429f";

	@Mock
	private RdaDailyRainfallClient client;

	@Mock
	private WeatherDailyRainfallStore store;

	@Mock
	private WeatherDailyRainfall saved;

	private final ObjectMapper objectMapper = new ObjectMapper();

	private WeatherDailyRainfallCollector collector;

	@BeforeEach
	void setUp() {
		collector = new WeatherDailyRainfallCollector(client, new RdaDailyRainfallParser(), store,
			new WeatherAssessmentJson(objectMapper));
	}

	@Test
	@DisplayName("공식 0mm를 원본 응답과 고정 SHA-256을 함께 저장한다")
	void savesOfficialZeroWithOriginalResponse() {
		when(client.fetch(STATION_CODE, OBSERVATION_DATE)).thenReturn(bytes(ZERO_RESPONSE));

		when(store.save(eq(STATION_ID), eq(STATION_CODE), eq(OBSERVATION_DATE), eq(new BigDecimal("0.000")),
			eq(ZERO_RESPONSE_SHA256), anyString())).thenReturn(saved);

		Optional<WeatherDailyRainfall> result = collector.collect(STATION_ID, STATION_CODE, OBSERVATION_DATE);

		assertThat(result).containsSame(saved);

		ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);

		verify(store).save(eq(STATION_ID), eq(STATION_CODE), eq(OBSERVATION_DATE), eq(new BigDecimal("0.000")),
			eq(ZERO_RESPONSE_SHA256), payloadCaptor.capture());

		JsonNode payload = objectMapper.readTree(payloadCaptor.getValue());

		assertThat(payload.isArray()).isTrue();
		assertThat(payload.size()).isEqualTo(1);
		assertThat(payload.get(0).isString()).isTrue();
		assertThat(payload.get(0).asString()).isEqualTo(ZERO_RESPONSE);
	}

	@Test
	@DisplayName("양수 일강수량도 반올림 없이 저장하고 저장 결과를 반환한다")
	void savesPositiveRainfall() {
		String response = ZERO_RESPONSE.replace("<rn>0</rn>", "<rn>12.345</rn>");

		when(client.fetch(STATION_CODE, OBSERVATION_DATE)).thenReturn(bytes(response));

		when(store.save(eq(STATION_ID), eq(STATION_CODE), eq(OBSERVATION_DATE), eq(new BigDecimal("12.345")),
			anyString(), anyString())).thenReturn(saved);

		Optional<WeatherDailyRainfall> result = collector.collect(STATION_ID, STATION_CODE, OBSERVATION_DATE);

		assertThat(result).containsSame(saved);
	}

	@ParameterizedTest(name = "사용할 수 없는 강수량 XML={0}")
	@ValueSource(strings = {"", "<rn/>", "<rn> </rn>", "<rn>-1</rn>", "<rn>-999.9</rn>"})
	@DisplayName("강수량이 누락되거나 무효이면 저장하지 않는다")
	void doesNotSaveUnavailableRainfall(String rainfallXml) {
		String response = ZERO_RESPONSE.replace("<rn>0</rn>", rainfallXml);

		when(client.fetch(STATION_CODE, OBSERVATION_DATE)).thenReturn(bytes(response));

		Optional<WeatherDailyRainfall> result = collector.collect(STATION_ID, STATION_CODE, OBSERVATION_DATE);

		assertThat(result).isEmpty();
		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("농진청이 자료 없음 코드 301을 반환하면 저장하지 않는다")
	void doesNotSaveNoDataResponse() {
		String response = """
			<response>
			    <header>
			        <result_Code>301</result_Code>
			    </header>
			</response>
			""";

		when(client.fetch(STATION_CODE, OBSERVATION_DATE)).thenReturn(bytes(response));

		Optional<WeatherDailyRainfall> result = collector.collect(STATION_ID, STATION_CODE, OBSERVATION_DATE);

		assertThat(result).isEmpty();
		verifyNoInteractions(store);
	}

	@ParameterizedTest(name = "잘못된 응답={0}")
	@ValueSource(strings = {"관측소 불일치", "날짜 불일치", "잘못된 강수량", "잘못된 XML"})
	@DisplayName("응답 검증에 실패하면 오류를 전달하고 저장하지 않는다")
	void doesNotSaveInvalidResponse(String scenario) {
		String response = switch (scenario) {
			case "관측소 불일치" -> ZERO_RESPONSE.replace("486803A001", "456871A001");
			case "날짜 불일치" -> ZERO_RESPONSE.replace("2026-07-07", "2026-07-06");
			case "잘못된 강수량" -> ZERO_RESPONSE.replace("<rn>0</rn>", "<rn>invalid</rn>");
			case "잘못된 XML" -> "<response>";
			default -> throw new IllegalArgumentException(scenario);
		};

		when(client.fetch(STATION_CODE, OBSERVATION_DATE)).thenReturn(bytes(response));

		assertThatThrownBy(() -> collector.collect(STATION_ID, STATION_CODE, OBSERVATION_DATE)).isInstanceOf(
			WeatherAssessmentRequestException.class);

		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("외부 API 오류를 자료 없음으로 숨기지 않고 전달한다")
	void propagatesClientFailure() {
		WeatherAssessmentRequestException failure = new WeatherAssessmentRequestException(
			HttpStatus.SERVICE_UNAVAILABLE, "DAILY_RAINFALL_API_UNAVAILABLE", "농진청 일강수량 API에 일시적으로 접근할 수 없습니다.");

		when(client.fetch(STATION_CODE, OBSERVATION_DATE)).thenThrow(failure);

		assertThatThrownBy(() -> collector.collect(STATION_ID, STATION_CODE, OBSERVATION_DATE)).isSameAs(failure);

		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("DB 저장 실패를 성공이나 자료 없음으로 바꾸지 않는다")
	void propagatesStoreFailure() {
		when(client.fetch(STATION_CODE, OBSERVATION_DATE)).thenReturn(bytes(ZERO_RESPONSE));

		IllegalStateException failure = new IllegalStateException("테스트용 저장 실패");

		when(store.save(eq(STATION_ID), eq(STATION_CODE), eq(OBSERVATION_DATE), any(BigDecimal.class), anyString(),
			anyString())).thenThrow(failure);

		assertThatThrownBy(() -> collector.collect(STATION_ID, STATION_CODE, OBSERVATION_DATE)).isSameAs(failure);
	}

	@ParameterizedTest(name = "관측소 ID={0}")
	@ValueSource(longs = {0L, -1L})
	@DisplayName("유효하지 않은 관측소 ID는 외부 조회 전에 거절한다")
	void rejectsInvalidStationId(long stationId) {
		assertThatThrownBy(() -> collector.collect(stationId, STATION_CODE, OBSERVATION_DATE)).isInstanceOf(
			IllegalArgumentException.class);

		verifyNoInteractions(client, store);
	}

	private static byte[] bytes(String value) {
		return value.getBytes(StandardCharsets.UTF_8);
	}
}