package com.wonday.insurance.claim;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.wonday.insurance.member.PublicAdminProperties;
import com.wonday.insurance.support.IntegrationTestSupport;

/** 공개 관리자 모드를 켠 통합 테스트의 공통 부모. */
@SpringBootTest(properties = "insurance.admin-public.enabled=true")
public abstract class AdminPublicIntegrationTestSupport extends IntegrationTestSupport {

	@MockitoSpyBean
	protected ClaimRepository claims;

	@MockitoSpyBean
	protected PublicAdminProperties mode;
}
