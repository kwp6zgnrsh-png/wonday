package com.wonday.insurance.support;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.wonday.insurance.banking.WonbankHttpClient;

/** 원뱅킹 HTTP 호출을 mock으로 대체하는 통합 테스트의 공통 부모. 원뱅킹 연동 설정은 기본값(비활성)이다. */
public abstract class WonbankMockIntegrationTestSupport extends IntegrationTestSupport {

	@MockitoBean
	protected WonbankHttpClient http;
}
