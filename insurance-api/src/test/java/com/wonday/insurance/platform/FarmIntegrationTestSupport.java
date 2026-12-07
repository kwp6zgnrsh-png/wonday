package com.wonday.insurance.platform;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.wonday.insurance.support.IntegrationTestSupport;

/**
 * 농업 플랫폼 연동(가입 확인·급여 계좌·내부 상태 API) 통합 테스트의 공통 부모.
 * 농업 서버 호출 클라이언트는 mock이므로 기능 플래그는 클라이언트 내부 분기에만 영향을 준다.
 */
@SpringBootTest(properties = {"insurance.farm.worker-verification-v2-enabled=true",
	"insurance.farm.salary-account-query-enabled=true", "insurance.internal.farm-service-token=status-test-token",
	"insurance.farm.service-token=opposite-direction-token"})
public abstract class FarmIntegrationTestSupport extends IntegrationTestSupport {

	@MockitoBean
	protected FarmPlatformClient farm;

	@MockitoBean
	protected FarmSalaryAccountClient salary;

	@MockitoSpyBean
	protected FarmPlatformProperties farmProperties;
}
