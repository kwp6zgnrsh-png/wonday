package com.wonday.insurance.support;

import java.time.Clock;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * 전체 애플리케이션 컨텍스트를 쓰는 통합 테스트의 공통 부모.
 *
 * <p>Spring은 설정(properties, @MockitoBean, @Import 등)이 완전히 같은 테스트끼리만 컨텍스트를 재사용한다.
 * 테스트마다 조금씩 다른 설정을 두면 매번 앱을 새로 띄우고 DB 마이그레이션을 다시 돌리게 되므로,
 * 공통 설정은 이 클래스와 src/test/resources/application.properties 에 모으고
 * 테스트 클래스에는 정말 필요한 차이만 남긴다.</p>
 *
 * <p>DB는 테스트 클래스가 시작될 때마다 {@link DatabaseResetTestExecutionListener}가 초기 상태로 되돌린다.</p>
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTestSupport {

	/**
	 * 실제 시스템 시계를 감싼 spy. 별도 설정이 없으면 실제 시각을 돌려준다.
	 * {@code when(clock.instant()).thenReturn(...)} 또는 {@link TestClocks#fix}로 고정하며,
	 * 각 테스트가 끝나면 자동으로 실제 시계로 돌아간다.
	 */
	@MockitoSpyBean
	protected Clock clock;
}
