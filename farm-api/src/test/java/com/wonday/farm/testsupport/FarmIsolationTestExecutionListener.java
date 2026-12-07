package com.wonday.farm.testsupport;

import javax.sql.DataSource;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

public final class FarmIsolationTestExecutionListener extends AbstractTestExecutionListener {
    // DirtiesContext(3000)보다 뒤, Transactional(4000)보다 앞이다.
    // after 단계는 역순이므로 롤백 후·컨텍스트 폐기 전에 정리한다.
    @Override public int getOrder() { return 3100; }
    @Override public void beforeTestMethod(TestContext context) throws Exception {
        LocalInsuranceStub.shared().reset();
        clean(context);
    }
    @Override public void afterTestMethod(TestContext context) throws Exception {
        try { clean(context); }
        finally { LocalInsuranceStub.shared().reset(); }
    }
    private void clean(TestContext context) throws Exception {
        var source = context.getApplicationContext().getBean(DataSource.class);
        IsolatedDatabaseCleaner.clean(source, MySqlTestDatabase.mainJdbcEndpoint(), MySqlTestDatabase.DATABASE);
    }
}
