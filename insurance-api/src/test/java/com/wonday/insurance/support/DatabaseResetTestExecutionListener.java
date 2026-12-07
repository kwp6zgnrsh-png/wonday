package com.wonday.insurance.support;

import javax.sql.DataSource;

import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

/**
 * 테스트 클래스가 시작되기 전에 그 클래스가 쓰는 컨텍스트의 DB를 초기 상태로 되돌린다.
 * META-INF/spring.factories 로 모든 Spring 테스트에 자동 등록된다. DataSource가 없는 슬라이스 테스트는 건너뛴다.
 */
public final class DatabaseResetTestExecutionListener extends AbstractTestExecutionListener {

	@Override
	public int getOrder() {
		// DirtiesContextBeforeModesTestExecutionListener(1500) 다음, 의존성 주입(2000) 전.
		return 1600;
	}

	@Override
	public void beforeTestClass(TestContext testContext) {
		testContext.getApplicationContext().getBeanProvider(DataSource.class).ifUnique(DatabaseReset::reset);
	}
}
