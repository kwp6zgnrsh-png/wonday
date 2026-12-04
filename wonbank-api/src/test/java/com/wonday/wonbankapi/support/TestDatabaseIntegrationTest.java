package com.wonday.wonbankapi.support;

import static org.assertj.core.api.Assertions.*;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("integration")
@DisplayName("공유 MySQL의 테스트 DB 격리 통합 테스트")
class TestDatabaseIntegrationTest {

	private static final TestDatabase FIRST = TestDatabase.create("wonbank_database_isolation_first_test");
	private static final TestDatabase SECOND = TestDatabase.create("wonbank_database_isolation_second_test");

	@Test
	@DisplayName("같은 MySQL 서버를 공유해도 다른 DB에서 테이블과 데이터를 분리한다")
	void sharesServerWithoutSharingSchemaOrRows() throws SQLException {
		try (Connection first = connect(FIRST);
			Connection second = connect(SECOND);
			Statement firstStatement = first.createStatement();
			Statement secondStatement = second.createStatement()) {
			assertThat(queryText(firstStatement, "SELECT @@server_uuid"))
				.isEqualTo(queryText(secondStatement, "SELECT @@server_uuid"));
			assertThat(queryText(firstStatement, "SELECT DATABASE()"))
				.isNotEqualTo(queryText(secondStatement, "SELECT DATABASE()"));

			firstStatement.execute("CREATE TABLE isolation_probe (id BIGINT PRIMARY KEY)");
			firstStatement.executeUpdate("INSERT INTO isolation_probe (id) VALUES (1)");

			assertThat(queryText(firstStatement, "SELECT COUNT(*) FROM isolation_probe")).isEqualTo("1");
			assertThat(queryText(secondStatement, """
				SELECT COUNT(*) FROM information_schema.tables
				WHERE table_schema = DATABASE() AND table_name = 'isolation_probe'
				""")).isEqualTo("0");

			secondStatement.execute("CREATE TABLE isolation_probe (id BIGINT PRIMARY KEY)");
			assertThat(queryText(secondStatement, "SELECT COUNT(*) FROM isolation_probe")).isEqualTo("0");

			// 다른 DB의 테이블 정리가 첫 DB의 데이터에 영향을 주지 않는다.
			secondStatement.execute("DROP TABLE isolation_probe");
			assertThat(queryText(firstStatement, "SELECT COUNT(*) FROM isolation_probe")).isEqualTo("1");
		}
	}

	private Connection connect(TestDatabase database) throws SQLException {
		return DriverManager.getConnection(database.getJdbcUrl(), database.getUsername(), database.getPassword());
	}

	private String queryText(Statement statement, String sql) throws SQLException {
		try (ResultSet result = statement.executeQuery(sql)) {
			assertThat(result.next()).isTrue();
			return result.getString(1);
		}
	}
}
