package com.wonday.insurance.weather;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.wonday.insurance.support.IntegrationTestSupport;

/** 기상 수집 통합 테스트의 공통 부모. 기상청(RDA) 호출은 mock, 저장소는 실제 동작을 감싼 spy다. */
@SpringBootTest(properties = "insurance.weather.service-key=test-only")
abstract class WeatherIntegrationTestSupport extends IntegrationTestSupport {

	@MockitoBean
	protected RdaWeatherClient provider;

	@MockitoSpyBean
	protected WeatherStationRepository stations;

	@MockitoSpyBean
	protected WeatherCollectionRepository originals;

	@MockitoSpyBean
	protected GyeonggiStations scope;
}
