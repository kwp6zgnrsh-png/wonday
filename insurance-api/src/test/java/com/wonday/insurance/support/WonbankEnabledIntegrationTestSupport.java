package com.wonday.insurance.support;

import org.springframework.boot.test.context.SpringBootTest;

/** 원뱅킹 연동을 켜고 HTTP 호출만 mock으로 대체하는 통합 테스트의 공통 부모. */
@SpringBootTest(properties = {"insurance.wonbank.enabled=true", "insurance.wonbank.base-url=http://127.0.0.1:18084",
	"insurance.wonbank.service-token=insurance-test-token"})
public abstract class WonbankEnabledIntegrationTestSupport extends WonbankMockIntegrationTestSupport {
}
