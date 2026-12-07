package com.wonday.farm.testsupport;

import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestPropertySource;

// 실제 비밀값이 아닌 공개된 테스트 전용 키다. 운영 설정을 상속하지 않는다.
@ActiveProfiles("farm-integration-isolated")
@TestPropertySource(properties = {
    "spring.config.location=classpath:/farm-integration-test.yaml",
    "spring.config.additional-location=",
    "spring.config.import=",
    "spring.datasource.url=jdbc:mysql://127.0.0.1:1/do_not_use_development_db",
    "spring.datasource.username=unused-test-only",
    "spring.datasource.password=unused-test-only",
    "spring.jpa.hibernate.ddl-auto=validate",
    "spring.flyway.enabled=true",
    "spring.flyway.clean-disabled=true",
    "farm.identity.lookup-mode=LEGACY",
    "farm.identity.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
    "farm.identity.hmac-key=ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8=",
    "farm.salary-account.encryption-key=QEFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFlaW1xdXl8=",
    "farm.insurance.service-token=",
    "farm.insurance-status.service-token=" + LocalInsuranceStub.SERVICE_TOKEN
})
@Import(MySqlTestDatabase.class)
@TestExecutionListeners(listeners = FarmIsolationTestExecutionListener.class,
    mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("farm-integration-mysql")
public abstract class FarmIntegrationTestSupport {
    // 실제 InsuranceStatusClient를 유지하되 목적지는 JVM 내부의 loopback 임시 포트뿐이다.
    @DynamicPropertySource
    static void externalInsurance(DynamicPropertyRegistry properties) {
        properties.add("farm.insurance-status.base-url", () -> LocalInsuranceStub.shared().baseUrl());
    }
}
