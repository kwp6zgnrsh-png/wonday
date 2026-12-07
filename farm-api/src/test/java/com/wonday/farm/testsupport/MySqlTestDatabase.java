package com.wonday.farm.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

// JVM 내 공유 컨테이너. 고정 호스트 포트·볼륨·기존 개발 DB·컨테이너 재사용은 금지한다.
@TestConfiguration(proxyBeanMethods = false)
public class MySqlTestDatabase {
    public static final String IMAGE = "mysql:8.4";
    public static final String DATABASE = "farm_db";
    private static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse(IMAGE))
        .withDatabaseName(DATABASE).withUsername("farm_test").withPassword("farm-test-only-password")
        .withReuse(false)
        .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci", "--default-time-zone=+00:00");
    private static final ThreadLocal<Set<String>> SCHEMAS = ThreadLocal.withInitial(LinkedHashSet::new);

    @Bean(destroyMethod = "")
    @ServiceConnection
    MySQLContainer mysqlContainer() { return MYSQL; }

    @Bean
    static ContainerDataSourceGuard containerDataSourceGuard() {
        return new ContainerDataSourceGuard(MySqlTestDatabase::mainJdbcEndpoint);
    }

    @Bean
    static ContainerFlywayMigrationStrategy containerFlywayMigrationStrategy() {
        return new ContainerFlywayMigrationStrategy(MySqlTestDatabase::mainJdbcEndpoint);
    }

    public static String mainJdbcEndpoint() {
        if (!MYSQL.isRunning()) throw new IllegalStateException("격리 MySQL 컨테이너가 준비되지 않았습니다.");
        return endpoint(DATABASE);
    }
    private static String endpoint(String database) {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MySQLContainer.MYSQL_PORT) + "/" + database;
    }
    public static Connection rootConnection(String database) throws SQLException {
        String url = rootJdbcUrl(database);
        Connection connection = DriverManager.getConnection(url, "root", MYSQL.getPassword());
        try {
            ContainerDataSourceGuard.requireEndpoint(connection.getMetaData().getURL(), endpoint(database));
            return connection;
        } catch (RuntimeException | SQLException error) {
            connection.close(); throw error;
        }
    }
    public static String rootJdbcUrl(String database) {
        if (database == null || !(database.isEmpty() || database.equals(DATABASE) || SCHEMAS.get().contains(database)))
            throw new IllegalArgumentException("현재 테스트가 만든 스키마만 사용할 수 있습니다.");
        MYSQL.start();
        // DATETIME은 시간대 없는 값이다. JDBC 시간대만 UTC로 강제하면 KST JVM의
        // getTimestamp().toLocalDateTime()에서 저장값이 이동하므로 기존 드라이버 기본값을 유지한다.
        // 서버의 +00:00 설정과 컨테이너·소유 스키마 연결 검사는 그대로 유지한다.
        return endpoint(database) + "?allowPublicKeyRetrieval=true&useSSL=false";
    }
    public static String rootPassword() { return MYSQL.getPassword(); }

    public static String createSchema(String prefix) throws SQLException {
        if (prefix == null || !prefix.matches("[a-z][a-z0-9_]{0,29}"))
            throw new IllegalArgumentException("테스트 스키마 접두어를 확인해 주세요.");
        String schema = prefix + "_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = rootConnection(""); var sql = connection.createStatement()) {
            sql.executeUpdate("CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
        SCHEMAS.get().add(schema);
        return schema;
    }
    public static void dropSchema(String schema) throws SQLException {
        if (!SCHEMAS.get().contains(schema))
            throw new IllegalArgumentException("현재 테스트가 만든 스키마만 삭제할 수 있습니다.");
        try (Connection connection = rootConnection(""); var sql = connection.createStatement()) {
            sql.executeUpdate("DROP DATABASE `" + schema + "`");
        }
        SCHEMAS.get().remove(schema);
    }
    public static void dropCreatedSchemas() throws SQLException {
        SQLException failure = null;
        for (String schema : List.copyOf(SCHEMAS.get())) {
            try { dropSchema(schema); }
            catch (SQLException error) { if (failure == null) failure = error; else failure.addSuppressed(error); }
        }
        if (SCHEMAS.get().isEmpty()) SCHEMAS.remove();
        if (failure != null) throw failure;
    }
}
