package com.wonday.insurance.assessment;

import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.wonday.insurance.support.IntegrationTestSupport;
import com.wonday.insurance.weather.RdaDailyRainfallClient;

/** 기상 계산 MySQL 통합 테스트의 공통 부모. 공식 일강수량 외부 호출은 mock으로 대체한다. */
@Import(AssessmentTestConfiguration.class)
abstract class AssessmentIntegrationTestSupport extends IntegrationTestSupport {

	@MockitoBean
	protected RdaDailyRainfallClient client;
}
