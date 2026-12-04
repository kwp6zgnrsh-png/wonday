package com.wonday.wonbankapi.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import org.testcontainers.mysql.MySQLContainer;

/**
 * 테스트 JVM에서는 MySQL을 한 번 기동하고, 테스트 클래스마다 별도 DB를 만든다.
 * JUnit의 클래스별 컨테이너 종료 대상에 등록하지 않으며 JVM 종료 시 Ryuk이 정리한다.
 */
public final class TestDatabase {

	private final String jdbcUrl;
	private final String username;
	private final String password;

	private TestDatabase(String jdbcUrl, String username, String password) {
		this.jdbcUrl = jdbcUrl;
		this.username = username;
		this.password = password;
	}

	public static synchronized TestDatabase create(String databaseName) {
		if (databaseName == null || !databaseName.matches("[a-z][a-z0-9_]{0,63}")) {
			throw new IllegalArgumentException("테스트 DB 이름은 64자 이하의 영문 소문자·숫자·밑줄이어야 합니다.");
		}

		MySQLContainer container = SharedContainer.MYSQL;
		String serverUrl = "jdbc:mysql://" + container.getHost() + ":"
			+ container.getMappedPort(3306) + "/";
		String connectionOptions = "?useSSL=false&allowPublicKeyRetrieval=true";

		try (Connection connection = DriverManager.getConnection(
			serverUrl + container.getDatabaseName() + connectionOptions, "root", container.getPassword());
			Statement statement = connection.createStatement()) {
			// 이미 쓰는 DB 이름의 재사용은 거절하여 클래스 간 격리를 유지한다.
			statement.execute("CREATE DATABASE `" + databaseName
				+ "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
			statement.execute("GRANT ALL PRIVILEGES ON `" + databaseName
				+ "`.* TO 'wonbank_test'@'%'");
		} catch (SQLException exception) {
			throw new IllegalStateException("클래스 전용 테스트 DB를 만들 수 없습니다: " + databaseName, exception);
		}

		String jdbcUrl = serverUrl + databaseName + connectionOptions;

		return new TestDatabase(jdbcUrl, container.getUsername(), container.getPassword());
	}

	public String getJdbcUrl() {
		return jdbcUrl;
	}

	public String getUsername() {
		return username;
	}

	public String getPassword() {
		return password;
	}

	private static final class SharedContainer {

		private static final MySQLContainer MYSQL = start();

		private static MySQLContainer start() {
			MySQLContainer container = new MySQLContainer("mysql:8.4")
				.withDatabaseName("wonbank_test_bootstrap")
				.withUsername("wonbank_test")
				.withPassword("wonbank-test-password")
				.withEnv("MYSQL_ROOT_HOST", "%");
			container.start();
			return container;
		}
	}
}
