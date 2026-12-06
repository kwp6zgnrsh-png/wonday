package com.wonday.insurance.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import org.testcontainers.mysql.MySQLContainer;

/* kwp6zgnrsh */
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
		validateName(databaseName);

		MySQLContainer container = SharedContainer.MYSQL;

		String serverUrl = "jdbc:mysql://" + container.getHost() + ":" + container.getMappedPort(3306) + "/";

		String options = "?useSSL=false&allowPublicKeyRetrieval=true&createDatabaseIfNotExist=true";
		// 기존 마이그레이션 테스트의 트리거 생성 등도 지원하기 위해
		// 임시 컨테이너 안에서만 root 계정을 사용한다.
		try (Connection connection = DriverManager.getConnection(serverUrl + container.getDatabaseName() + options,
			"root", container.getPassword()); Statement statement = connection.createStatement()) {
			// 같은 DB를 다른 컨텍스트가 재사용하지 않도록
			// IF NOT EXISTS는 사용하지 않는다.
			statement.execute(
				"CREATE DATABASE `" + databaseName + "` CHARACTER SET utf8mb4" + " COLLATE utf8mb4_0900_ai_ci");
		} catch (SQLException exception) {
			throw new IllegalStateException("테스트 전용 DB를 생성하지 못했습니다: " + databaseName, exception);
		}

		return new TestDatabase(serverUrl + databaseName + options, "root", container.getPassword());
	}

	static void validateName(String databaseName) {
		if (databaseName == null || databaseName.length() > 64 || !databaseName.matches(
			"insurance_test_[A-Za-z0-9_-]+")) {
			throw new IllegalArgumentException("보험 테스트 DB 이름 형식이 올바르지 않습니다.");
		}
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

	@Override
	public String toString() {
		return "TestDatabase[REDACTED]";
	}

	/* kwp6zgnrsh */
	private static final class SharedContainer {

		private static final MySQLContainer MYSQL = start();

		private static MySQLContainer start() {
			MySQLContainer container = new MySQLContainer("mysql:8.4").withDatabaseName("insurance_test_bootstrap")
				.withUsername("insurance_test")
				.withPassword("insurance-test-password")
				.withEnv("MYSQL_ROOT_HOST", "%");

			container.start();

			return container;
		}
	}
}