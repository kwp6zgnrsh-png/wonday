package com.wonday.farm.testsupport;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

public final class IsolatedDatabaseCleaner {
    private IsolatedDatabaseCleaner() {}
    public static void clean(DataSource source, String endpoint, String schema) throws SQLException {
        // 이 검사를 통과하기 전에는 getConnection()조차 호출하지 않는다.
        ContainerDataSourceGuard.requireDataSource(source, endpoint);
        try (Connection connection = source.getConnection()) {
            ContainerDataSourceGuard.requireConnection(connection, endpoint, schema);
            if (!connection.getAutoCommit())
                throw new IllegalStateException("테스트 데이터 정리는 트랜잭션 바깥에서만 가능합니다.");
            List<String> tables = new ArrayList<>();
            try (var sql = connection.prepareStatement("SELECT TABLE_NAME FROM information_schema.TABLES "
                    + "WHERE TABLE_SCHEMA=? AND TABLE_TYPE='BASE TABLE' ORDER BY TABLE_NAME")) {
                sql.setString(1, schema);
                try (var rows = sql.executeQuery()) {
                    while (rows.next()) {
                        String name = rows.getString(1);
                        if (!name.equals("flyway_schema_history")) {
                            if (!name.matches("[a-z][a-z0-9_]*"))
                                throw new IllegalStateException("검증하지 않은 테이블 이름입니다.");
                            tables.add(name);
                        }
                    }
                }
            }
            try (var sql = connection.createStatement()) {
                Throwable deleteFailure = null;
                try {
                    sql.execute("SET FOREIGN_KEY_CHECKS=0");
                    // TRUNCATE·AUTO_INCREMENT 초기화·Flyway clean은 하지 않는다.
                    for (String table : tables) sql.executeUpdate("DELETE FROM `" + table + "`");
                } catch (SQLException | RuntimeException | Error failure) {
                    deleteFailure = failure; throw failure;
                } finally {
                    try { sql.execute("SET FOREIGN_KEY_CHECKS=1"); }
                    catch (SQLException | RuntimeException | Error restoreFailure) {
                        // 외래키 검사가 복원되지 않은 연결은 풀로 돌려보내지 않는다.
                        try { ((com.zaxxer.hikari.HikariDataSource) source).evictConnection(connection); }
                        catch (RuntimeException | Error evictionFailure) {
                            if (evictionFailure != restoreFailure) restoreFailure.addSuppressed(evictionFailure);
                        }
                        if (deleteFailure != null) {
                            if (deleteFailure != restoreFailure) deleteFailure.addSuppressed(restoreFailure);
                        } else throw restoreFailure;
                    }
                }
            }
        }
    }
}
