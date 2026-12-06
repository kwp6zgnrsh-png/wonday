package com.wonday.farm.testsupport;

import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

// Boot의 Flyway 전용 SimpleDriverDataSource도 실제 migrate() 전에 검증한다.
public final class ContainerFlywayMigrationStrategy implements FlywayMigrationStrategy {
    private final Supplier<String> expectedEndpoint;
    public ContainerFlywayMigrationStrategy(Supplier<String> expectedEndpoint) { this.expectedEndpoint = expectedEndpoint; }
    @Override public void migrate(Flyway flyway) {
        ContainerDataSourceGuard.requireMigrationDataSource(flyway.getConfiguration().getDataSource(), expectedEndpoint.get());
        flyway.migrate();
    }
}
