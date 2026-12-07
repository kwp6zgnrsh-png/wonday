package com.wonday.farm.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

// DB·Docker·Spring·모의 HTTP 서버를 시작하지 않는 공통 기반 단위 테스트.
class IntegrationIsolationSupportTest {
    private static final String ENDPOINT = "jdbc:mysql://127.0.0.1:49199/farm_db";

    @Test void isolatedYamlBindsBoundedConnectionPoolWithoutOpeningDatabase() throws Exception {
        // 연결을 만들지 않는 HikariConfig에 실제 YAML을 바인딩해 잘못된 설정 경로도 검출한다.
        var environment = new org.springframework.core.env.StandardEnvironment();
        var loader = new org.springframework.boot.env.YamlPropertySourceLoader();
        for (var source : loader.load("isolated-test", new org.springframework.core.io.ClassPathResource("farm-integration-test.yaml"))) {
            environment.getPropertySources().addFirst(source);
        }
        var config = org.springframework.boot.context.properties.bind.Binder.get(environment)
            .bind("spring.datasource.hikari", org.springframework.boot.context.properties.bind.Bindable.of(com.zaxxer.hikari.HikariConfig.class))
            .get();
        assertThat(config.getMaximumPoolSize()).isEqualTo(4);
        assertThat(config.getMinimumIdle()).isEqualTo(1);
        assertThat(config.getMaximumPoolSize()).isGreaterThanOrEqualTo(3);
        assertThat(config.getMinimumIdle()).isLessThan(config.getMaximumPoolSize());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"jdbc:mysql://127.0.0.1:3306/farm_db", "jdbc:mysql://production:49199/farm_db",
        "jdbc:mysql://127.0.0.1:49199/farm_db_other", "jdbc:mysql://127.0.0.1:49199/other", "jdbc:h2:mem:test"})
    void wrongEndpointIsRejectedBeforeOpeningAConnection(String url) throws Exception {
        HikariDataSource source = mock(HikariDataSource.class);
        when(source.getJdbcUrl()).thenReturn(url);
        assertThatThrownBy(() -> IsolatedDatabaseCleaner.clean(source, ENDPOINT, "farm_db"))
            .isInstanceOf(IllegalStateException.class);
        verify(source, never()).getConnection();
    }

    @Test void acceptsOnlyTheExactContainerDatabaseWithOptionalDriverParameters() {
        ContainerDataSourceGuard.requireEndpoint(ENDPOINT, ENDPOINT);
        ContainerDataSourceGuard.requireEndpoint(ENDPOINT + "?useSSL=false", ENDPOINT);
    }

    @Test void unsupportedDataSourceIsRejectedWithoutConnecting() throws Exception {
        DataSource source = mock(DataSource.class);
        assertThatThrownBy(() -> ContainerDataSourceGuard.requireDataSource(source, ENDPOINT))
            .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(source);
    }

    @Test void beanGuardChecksTheDataSourceBeforeItsConsumersUseIt() throws Exception {
        HikariDataSource source = mock(HikariDataSource.class);
        when(source.getJdbcUrl()).thenReturn("jdbc:mysql://127.0.0.1:3306/farm_db");
        var guard = new ContainerDataSourceGuard(() -> ENDPOINT);
        assertThatThrownBy(() -> guard.postProcessAfterInitialization(source, "dataSource"))
            .isInstanceOf(IllegalStateException.class);
        verify(source, never()).getConnection();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"jdbc:mysql://127.0.0.1:3306/farm_db", "jdbc:mysql://production:49199/farm_db",
        "jdbc:mysql://127.0.0.1:49199/farm_db_other", "jdbc:mysql://127.0.0.1:49199/other", "jdbc:h2:mem:test"})
    void flywayDedicatedDataSourceIsCheckedBeforeMigrateOrConnect(String url) throws Exception {
        var source = mock(org.springframework.jdbc.datasource.SimpleDriverDataSource.class);
        var configuration = mock(org.flywaydb.core.api.configuration.Configuration.class);
        var flyway = mock(org.flywaydb.core.Flyway.class);
        when(source.getUrl()).thenReturn(url);
        when(configuration.getDataSource()).thenReturn(source);
        when(flyway.getConfiguration()).thenReturn(configuration);
        assertThatThrownBy(() -> new ContainerFlywayMigrationStrategy(() -> ENDPOINT).migrate(flyway))
            .isInstanceOf(IllegalStateException.class);
        verify(flyway, never()).migrate(); verify(source, never()).getConnection();
    }

    @Test void flywayStrategyPreservesNormalMigrationAfterCheckingDedicatedUrl() throws Exception {
        var source = mock(org.springframework.jdbc.datasource.SimpleDriverDataSource.class);
        var configuration = mock(org.flywaydb.core.api.configuration.Configuration.class);
        var flyway = mock(org.flywaydb.core.Flyway.class);
        when(source.getUrl()).thenReturn(ENDPOINT + "?useSSL=false");
        when(configuration.getDataSource()).thenReturn(source);
        when(flyway.getConfiguration()).thenReturn(configuration);
        new ContainerFlywayMigrationStrategy(() -> ENDPOINT).migrate(flyway);
        var order = inOrder(source, flyway);
        order.verify(source).getUrl(); order.verify(flyway).migrate();
        verify(source, never()).getConnection();
    }

    @Test void unsupportedFlywayDataSourceIsRejectedWithoutConnecting() throws Exception {
        DataSource source = mock(DataSource.class);
        var configuration = mock(org.flywaydb.core.api.configuration.Configuration.class);
        var flyway = mock(org.flywaydb.core.Flyway.class);
        when(configuration.getDataSource()).thenReturn(source);
        when(flyway.getConfiguration()).thenReturn(configuration);
        assertThatThrownBy(() -> new ContainerFlywayMigrationStrategy(() -> ENDPOINT).migrate(flyway))
            .isInstanceOf(IllegalStateException.class);
        verify(flyway, never()).migrate(); verifyNoInteractions(source);
    }

    @Test void changedActualConnectionIsRejectedBeforeAnyCleanupSql() throws Exception {
        HikariDataSource source = mock(HikariDataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(source.getJdbcUrl()).thenReturn(ENDPOINT); when(source.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn("jdbc:mysql://127.0.0.1:3306/farm_db");
        assertThatThrownBy(() -> IsolatedDatabaseCleaner.clean(source, ENDPOINT, "farm_db"))
            .isInstanceOf(IllegalStateException.class);
        verify(connection, never()).createStatement();
        verify(connection, never()).prepareStatement(anyString());
        verify(connection).close();
    }

    @Test void cleanupKeepsFlywayHistoryAndRestoresForeignKeysWhenDeleteFails() throws Exception {
        HikariDataSource source = mock(HikariDataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        PreparedStatement tables = mock(PreparedStatement.class);
        ResultSet rows = mock(ResultSet.class);
        Statement sql = mock(Statement.class);
        when(source.getJdbcUrl()).thenReturn(ENDPOINT); when(source.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata); when(metadata.getURL()).thenReturn(ENDPOINT);
        when(connection.getCatalog()).thenReturn("farm_db"); when(connection.getAutoCommit()).thenReturn(true);
        when(connection.prepareStatement(anyString())).thenReturn(tables);
        when(tables.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, true, true, false);
        when(rows.getString(1)).thenReturn("flyway_schema_history", "member", "work_schedule");
        when(connection.createStatement()).thenReturn(sql);
        when(sql.executeUpdate("DELETE FROM `work_schedule`")).thenThrow(new SQLException("test-only failure"));
        assertThatThrownBy(() -> IsolatedDatabaseCleaner.clean(source, ENDPOINT, "farm_db"))
            .isInstanceOf(SQLException.class).hasMessage("test-only failure");
        var order = inOrder(sql);
        order.verify(sql).execute("SET FOREIGN_KEY_CHECKS=0");
        order.verify(sql).executeUpdate("DELETE FROM `member`");
        order.verify(sql).executeUpdate("DELETE FROM `work_schedule`");
        order.verify(sql).execute("SET FOREIGN_KEY_CHECKS=1");
        verify(sql, never()).executeUpdate("DELETE FROM `flyway_schema_history`");
        verify(connection).close();
    }

    @Test void failedForeignKeyRestoreEvictsTheConnectionInsteadOfReusingIt() throws Exception {
        HikariDataSource source = mock(HikariDataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        PreparedStatement tables = mock(PreparedStatement.class);
        ResultSet rows = mock(ResultSet.class);
        Statement sql = mock(Statement.class);
        when(source.getJdbcUrl()).thenReturn(ENDPOINT); when(source.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata); when(metadata.getURL()).thenReturn(ENDPOINT);
        when(connection.getCatalog()).thenReturn("farm_db"); when(connection.getAutoCommit()).thenReturn(true);
        when(connection.prepareStatement(anyString())).thenReturn(tables); when(tables.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(false); when(connection.createStatement()).thenReturn(sql);
        when(sql.execute("SET FOREIGN_KEY_CHECKS=1")).thenThrow(new SQLException("restore failed"));
        assertThatThrownBy(() -> IsolatedDatabaseCleaner.clean(source, ENDPOINT, "farm_db"))
            .isInstanceOf(SQLException.class).hasMessage("restore failed");
        verify(source).evictConnection(connection);
        verify(connection).close();
    }

    @Test void runtimeDeleteFailureRemainsPrimaryWhenRestoreAlsoFails() throws Exception {
        HikariDataSource source = mock(HikariDataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        PreparedStatement tables = mock(PreparedStatement.class);
        ResultSet rows = mock(ResultSet.class);
        Statement sql = mock(Statement.class);
        when(source.getJdbcUrl()).thenReturn(ENDPOINT); when(source.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata); when(metadata.getURL()).thenReturn(ENDPOINT);
        when(connection.getCatalog()).thenReturn("farm_db"); when(connection.getAutoCommit()).thenReturn(true);
        when(connection.prepareStatement(anyString())).thenReturn(tables); when(tables.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, false); when(rows.getString(1)).thenReturn("member");
        when(connection.createStatement()).thenReturn(sql);
        RuntimeException deletion = new IllegalStateException("delete failed");
        SQLException restore = new SQLException("restore failed");
        when(sql.executeUpdate(anyString())).thenThrow(deletion);
        when(sql.execute("SET FOREIGN_KEY_CHECKS=1")).thenThrow(restore);
        assertThatThrownBy(() -> IsolatedDatabaseCleaner.clean(source, ENDPOINT, "farm_db"))
            .isSameAs(deletion).satisfies(error -> assertThat(error.getSuppressed()).containsExactly(restore));
        verify(source).evictConnection(connection); verify(connection).close();
    }

    @Test void cleanupListenerRunsOutsideTestManagedTransactionAndConfigDoesNotImportEnv() {
        assertThat(new FarmIsolationTestExecutionListener().getOrder())
            .isGreaterThan(new org.springframework.test.context.support.DirtiesContextTestExecutionListener().getOrder())
            .isLessThan(new org.springframework.test.context.transaction.TransactionalTestExecutionListener().getOrder());
        var settings = Arrays.asList(FarmIntegrationTestSupport.class.getAnnotation(TestPropertySource.class).properties());
        assertThat(settings).contains("spring.config.import=", "spring.config.additional-location=",
            "spring.config.location=classpath:/farm-integration-test.yaml", "spring.flyway.clean-disabled=true");
        var keys = settings.stream().filter(v -> v.startsWith("farm.identity.encryption-key=")
            || v.startsWith("farm.identity.hmac-key=") || v.startsWith("farm.salary-account.encryption-key="))
            .map(v -> v.substring(v.indexOf('=') + 1)).toList();
        assertThat(keys).hasSize(3).doesNotHaveDuplicates();
        for (String key : keys) assertThat(java.util.Base64.getDecoder().decode(key)).hasSize(32);
    }
}
