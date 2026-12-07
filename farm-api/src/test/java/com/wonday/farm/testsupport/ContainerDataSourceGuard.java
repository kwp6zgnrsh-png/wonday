package com.wonday.farm.testsupport;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;

// 애플리케이션 Hikari 빈은 후처리기로, Flyway 전용 연결은 마이그레이션 전략으로 검사한다.
public final class ContainerDataSourceGuard implements BeanPostProcessor, PriorityOrdered {
    private final Supplier<String> expectedEndpoint;
    public ContainerDataSourceGuard(Supplier<String> expectedEndpoint) { this.expectedEndpoint = expectedEndpoint; }
    @Override public int getOrder() { return Ordered.HIGHEST_PRECEDENCE; }
    @Override public Object postProcessAfterInitialization(Object bean, String name) {
        if (bean instanceof DataSource source) requireDataSource(source, expectedEndpoint.get());
        return bean;
    }
    public static void requireDataSource(DataSource source, String expectedEndpoint) {
        if (!(source instanceof HikariDataSource hikari))
            throw new IllegalStateException("격리 테스트는 검증 가능한 Hikari DataSource만 허용합니다.");
        requireEndpoint(hikari.getJdbcUrl(), expectedEndpoint);
    }
    public static void requireMigrationDataSource(DataSource source, String expectedEndpoint) {
        if (source instanceof HikariDataSource) requireDataSource(source, expectedEndpoint);
        else if (source instanceof org.springframework.jdbc.datasource.SimpleDriverDataSource driver)
            requireEndpoint(driver.getUrl(), expectedEndpoint);
        else throw new IllegalStateException("검증할 수 없는 Flyway 전용 JDBC 연결을 차단했습니다.");
    }
    public static void requireEndpoint(String actual, String expected) {
        if (expected == null || !expected.startsWith("jdbc:mysql://") || expected.contains("?")
                || actual == null || !(actual.equals(expected) || actual.startsWith(expected + "?")))
            throw new IllegalStateException("격리 MySQL 컨테이너와 다른 JDBC 연결을 차단했습니다.");
    }
    public static void requireConnection(Connection connection, String expected, String schema) throws SQLException {
        requireEndpoint(connection.getMetaData().getURL(), expected);
        if (!schema.equals(connection.getCatalog()))
            throw new IllegalStateException("격리 MySQL의 대상 스키마가 아닙니다.");
    }
}
