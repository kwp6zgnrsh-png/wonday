package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import com.wonday.insurance.assessment.WeatherAssessmentPreparationService.Ready;
import com.wonday.insurance.assessment.WeatherAssessmentPreparationService.Replay;
import com.wonday.insurance.assessment.WeatherAssessmentRequest.CancellationReason;
import com.wonday.insurance.assessment.WeatherAssessmentRequest.Work;
import com.wonday.insurance.assessment.WeatherAssessmentRequestService.Creation;
import com.wonday.insurance.weather.WeatherDailyRainfall;
import com.wonday.insurance.weather.WeatherDailyRainfallCollector;
import com.wonday.insurance.work.WorkGroupId;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("기상 계산 요청 수집 흐름 단위 테스트")
class WeatherAssessmentRequestFacadeTest {

	private static final long ADMIN_ID = 10L;
	private static final long CLAIM_ID = 20L;
	private static final long STATION_ID = 30L;

	private static final String STATION_CODE = "486803A001";

	private static final String REQUEST_ID = "11111111-2222-4333-8444-555555555555";

	private static final String SOURCE_FINGERPRINT = "a".repeat(64);

	private static final LocalDate WORK_DATE = LocalDate.of(2026, 7, 8);

	private static final LocalDate PREVIOUS_DATE = LocalDate.of(2026, 7, 7);

	@Mock
	private WeatherAssessmentPreparationService preparation;

	@Mock
	private WeatherDailyRainfallCollector rainfallCollector;

	@Mock
	private WeatherAssessmentRequestService requests;

	@Mock
	private WeatherDailyRainfall rainfall;

	@Mock
	private Creation created;

	@Mock
	private Creation existing;

	private WeatherAssessmentRequestFacade facade;

	@BeforeEach
	void setUp() {
		facade = new WeatherAssessmentRequestFacade(preparation, rainfallCollector, requests);
	}

	@ParameterizedTest(name = "취소 사유={0}")
	@EnumSource(value = CancellationReason.class, names = {"RAIN", "WIND"})
	@DisplayName("R1은 준비 후 전날 일강수량을 수집하고 최종 요청을 생성한다")
	void collectsRainfallBeforeCreatingR1(CancellationReason reason) {
		when(preparation.prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID)).thenReturn(ready(reason));

		when(rainfallCollector.collect(STATION_ID, STATION_CODE, PREVIOUS_DATE)).thenReturn(Optional.of(rainfall));

		stubCreation();

		Creation result = facade.create(ADMIN_ID, CLAIM_ID, REQUEST_ID);

		assertThat(result).isSameAs(created);

		InOrder order = inOrder(preparation, rainfallCollector, requests);

		order.verify(preparation).prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID);

		order.verify(rainfallCollector).collect(STATION_ID, STATION_CODE, PREVIOUS_DATE);

		order.verify(requests).createPrepared(ADMIN_ID, CLAIM_ID, REQUEST_ID, SOURCE_FINGERPRINT);

		verifyNoMoreInteractions(preparation, rainfallCollector, requests);
	}

	@Test
	@DisplayName("공식 일강수량이 없어도 최종 계산 요청 생성을 진행한다")
	void createsRequestWhenOfficialRainfallIsMissing() {
		when(preparation.prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID)).thenReturn(ready(CancellationReason.RAIN));

		when(rainfallCollector.collect(STATION_ID, STATION_CODE, PREVIOUS_DATE)).thenReturn(Optional.empty());

		stubCreation();

		Creation result = facade.create(ADMIN_ID, CLAIM_ID, REQUEST_ID);

		assertThat(result).isSameAs(created);

		verify(requests).createPrepared(ADMIN_ID, CLAIM_ID, REQUEST_ID, SOURCE_FINGERPRINT);
	}

	@Test
	@DisplayName("R2는 일강수량을 수집하지 않고 최종 요청을 생성한다")
	void skipsRainfallCollectionForR2() {
		when(preparation.prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID)).thenReturn(ready(CancellationReason.HEAT));

		stubCreation();

		Creation result = facade.create(ADMIN_ID, CLAIM_ID, REQUEST_ID);

		assertThat(result).isSameAs(created);
		verifyNoInteractions(rainfallCollector);

		InOrder order = inOrder(preparation, requests);

		order.verify(preparation).prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID);

		order.verify(requests).createPrepared(ADMIN_ID, CLAIM_ID, REQUEST_ID, SOURCE_FINGERPRINT);
	}

	@Test
	@DisplayName("기존 요청이면 외부 수집이나 새 생성 없이 기존 응답을 반환한다")
	void returnsReplayWithoutCollectingOrCreating() {
		when(preparation.prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID)).thenReturn(new Replay(existing));

		Creation result = facade.create(ADMIN_ID, CLAIM_ID, REQUEST_ID);

		assertThat(result).isSameAs(existing);
		verifyNoInteractions(rainfallCollector, requests);
	}

	@Test
	@DisplayName("준비 검증이 실패하면 외부 수집과 최종 생성을 실행하지 않는다")
	void stopsWhenPreparationFails() {
		WeatherAssessmentRequestException failure = new WeatherAssessmentRequestException(HttpStatus.CONFLICT,
			"CLAIM_NOT_REVIEWING", "심사 중인 청구만 계산을 요청할 수 있습니다.");

		when(preparation.prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID)).thenThrow(failure);

		assertThatThrownBy(() -> facade.create(ADMIN_ID, CLAIM_ID, REQUEST_ID)).isSameAs(failure);

		verifyNoInteractions(rainfallCollector, requests);
	}

	@Test
	@DisplayName("외부 수집이 실패하면 오류를 전달하고 최종 생성을 실행하지 않는다")
	void stopsWhenCollectionFails() {
		when(preparation.prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID)).thenReturn(ready(CancellationReason.RAIN));

		WeatherAssessmentRequestException failure = new WeatherAssessmentRequestException(
			HttpStatus.SERVICE_UNAVAILABLE, "DAILY_RAINFALL_API_UNAVAILABLE", "농진청 일강수량 API에 일시적으로 접근할 수 없습니다.");

		when(rainfallCollector.collect(STATION_ID, STATION_CODE, PREVIOUS_DATE)).thenThrow(failure);

		assertThatThrownBy(() -> facade.create(ADMIN_ID, CLAIM_ID, REQUEST_ID)).isSameAs(failure);

		verifyNoInteractions(requests);
	}

	@Test
	@DisplayName("최종 원본 재검증이 실패하면 오류를 그대로 전달한다")
	void propagatesSourceChangeAfterCollection() {
		when(preparation.prepare(ADMIN_ID, CLAIM_ID, REQUEST_ID)).thenReturn(ready(CancellationReason.RAIN));

		when(rainfallCollector.collect(STATION_ID, STATION_CODE, PREVIOUS_DATE)).thenReturn(Optional.of(rainfall));

		WeatherAssessmentRequestException failure = new WeatherAssessmentRequestException(HttpStatus.CONFLICT,
			"ASSESSMENT_SOURCE_CHANGED", "일강수량 조회 중 청구 원본이나 관측소가 변경되었습니다.");

		when(requests.createPrepared(ADMIN_ID, CLAIM_ID, REQUEST_ID, SOURCE_FINGERPRINT)).thenThrow(failure);

		assertThatThrownBy(() -> facade.create(ADMIN_ID, CLAIM_ID, REQUEST_ID)).isSameAs(failure);

		verify(rainfallCollector).collect(STATION_ID, STATION_CODE, PREVIOUS_DATE);
	}

	private void stubCreation() {
		when(requests.createPrepared(ADMIN_ID, CLAIM_ID, REQUEST_ID, SOURCE_FINGERPRINT)).thenReturn(created);
	}

	private Ready ready(CancellationReason reason) {
		WeatherAssessmentRequest request = new WeatherAssessmentRequest("weather-score.v1", REQUEST_ID, CLAIM_ID,
			STATION_CODE, reason, new Work(WORK_DATE, "08:00", "17:00", "Asia/Seoul", WorkGroupId.OPEN_FIELD_HARVEST),
			List.of(), List.of());

		return new Ready(STATION_ID, request, SOURCE_FINGERPRINT);
	}
}