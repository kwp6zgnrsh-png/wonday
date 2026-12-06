package com.wonday.farm.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.wonday.farm.insurance.status.InsuranceEnrollmentStatus;
import com.wonday.farm.insurance.status.InsuranceStatusClient;
import com.wonday.farm.insurance.status.InsuranceStatusException;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.member.identity.IdentityCrypto;
import com.wonday.farm.salary.crypto.SalaryAccountCrypto;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

@Tag("integration")
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FarmIntegrationEnvironmentTests extends FarmIntegrationTestSupport {
    @Autowired DataSource source;
    @Autowired Environment environment;
    @Autowired MemberRepository members;
    @Autowired IdentityCrypto identity;
    @Autowired SalaryAccountCrypto account;
    @Autowired InsuranceStatusClient insurance;

    @Test @Order(1)
    void onlyTestConfigurationAndContainerDatabaseAreUsed() throws Exception {
        assertThat(environment.getProperty("spring.config.location")).isEqualTo("classpath:/farm-integration-test.yaml");
        assertThat(environment.getProperty("spring.config.import")).isEmpty();
        assertThat(environment.getProperty("spring.config.additional-location")).isEmpty();
        assertThat(environment.getProperty("farm.insurance-status.base-url")).isEqualTo(LocalInsuranceStub.shared().baseUrl());
        identity.requireConfigured(); account.requireConfigured();
        ContainerDataSourceGuard.requireDataSource(source, MySqlTestDatabase.mainJdbcEndpoint());
        try (var connection = source.getConnection(); var sql = connection.createStatement()) {
            ContainerDataSourceGuard.requireConnection(connection, MySqlTestDatabase.mainJdbcEndpoint(), MySqlTestDatabase.DATABASE);
            try (var rows = sql.executeQuery("SELECT @@character_set_database, @@collation_database, @@session.time_zone")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("utf8mb4");
                assertThat(rows.getString(2)).isEqualTo("utf8mb4_0900_ai_ci");
                assertThat(rows.getString(3)).isEqualTo("+00:00");
            }
        }
    }

    @Test @Order(2)
    void committedFixtureAndConfiguredInsuranceReplyAreUsableWithinThisTest() {
        assertThat(members.count()).isZero();
        // 수동 삭제·@Transactional 없이 커밋해 다음 테스트의 공통 정리 효과를 확인한다.
        members.saveAndFlush(new Member("isolation-" + UUID.randomUUID(), "test-hash", "가상 격리 회원", MemberRole.WORKER));
        assertThat(members.count()).isEqualTo(1);
        LocalInsuranceStub.shared().reply(200, "{\"status\":\"INSURED\"}");
        assertThat(insurance.find(7)).isEqualTo(InsuranceEnrollmentStatus.INSURED);
    }

    @Test @Order(3)
    void nextTestCannotSeePreviousCommittedDataOrReply() {
        assertThat(members.count()).isZero();
        assertThat(LocalInsuranceStub.shared().requestedPaths()).isEmpty();
        assertThatThrownBy(() -> insurance.find(7)).isInstanceOf(InsuranceStatusException.class);
    }
}
