package com.wonday.insurance.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;


import javax.sql.DataSource;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.testcontainers.mysql.MySQLContainer;


/* kwp6zgnrsh */
public final class TestDatabase {

	private static final String OPTIONS = "?useSSL=false&allowPublicKeyRetrieval=true&createDatabaseIfNotExist=true";

	// 이 JVM이 만든 DB. 재사용 컨테이너에 DB가 쌓이지 않도록 JVM 종료 시 지운다.
	private static final Set<String> CREATED_DATABASES = ConcurrentHashMap.newKeySet();

	private static HikariDataSource serverDataSource;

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

		String serverUrl = serverUrl(container);

		// 기존 마이그레이션 테스트의 트리거 생성 등도 지원하기 위해
		// 임시 컨테이너 안에서만 root 계정을 사용한다.
		try (Connection connection = DriverManager.getConnection(serverUrl + container.getDatabaseName() + OPTIONS,
			"root", container.getPassword()); Statement statement = connection.createStatement()) {
			// 같은 DB를 다른 컨텍스트가 재사용하지 않도록
			// IF NOT EXISTS는 사용하지 않는다.
			statement.execute(
				"CREATE DATABASE `" + databaseName + "` CHARACTER SET utf8mb4" + " COLLATE utf8mb4_0900_ai_ci");
		} catch (SQLException exception) {
			throw new IllegalStateException("테스트 전용 DB를 생성하지 못했습니다: " + databaseName, exception);
		}

		CREATED_DATABASES.add(databaseName);

		return new TestDatabase(serverUrl + databaseName + OPTIONS, "root", container.getPassword());
	}

	/**
	 * Spring 컨텍스트 없이 공유 MySQL 서버에 접속하는 DataSource.
	 * 마이그레이션 테스트가 임시 스키마를 만들고 지울 때 사용한다. 접속 DB는 부트스트랩 DB다.
	 */
	public static synchronized DataSource serverDataSource() {
		if (serverDataSource == null) {
			MySQLContainer container = SharedContainer.MYSQL;

			HikariConfig config = new HikariConfig();
			config.setPoolName("insurance-test-server");
			config.setJdbcUrl(serverUrl(container) + container.getDatabaseName() + OPTIONS);
			config.setUsername("root");
			config.setPassword(container.getPassword());
			config.setMaximumPoolSize(2);
			config.setMinimumIdle(0);

			serverDataSource = new HikariDataSource(config);
		}

		return serverDataSource;
	}

	// 테스트 지원 코드가 직접 만든 보조 DB(초기 데이터 사본 등)도 종료 시 함께 지운다.
	static void trackDatabase(String databaseName) {
		CREATED_DATABASES.add(databaseName);
	}

	static void validateName(String databaseName) {
		if (databaseName == null || databaseName.length() > 64 || !databaseName.matches(
			"insurance_test_[A-Za-z0-9_-]+")) {
			throw new IllegalArgumentException("보험 테스트 DB 이름 형식이 올바르지 않습니다.");
		}
	}

	private static String serverUrl(MySQLContainer container) {
		return "jdbc:mysql://" + container.getHost() + ":" + container.getMappedPort(3306) + "/";
	}

	private static void dropCreatedDatabases() {
		if (CREATED_DATABASES.isEmpty()) {
			return;
		}

		try {
			MySQLContainer container = SharedContainer.MYSQL;

			if (!container.isRunning()) {
				return;
			}

			try (Connection connection = DriverManager.getConnection(
				serverUrl(container) + container.getDatabaseName() + OPTIONS, "root", container.getPassword());
				 Statement statement = connection.createStatement()) {
				for (String databaseName : CREATED_DATABASES) {
					statement.execute("DROP DATABASE IF EXISTS `" + databaseName + "`");
				}
			}
		} catch (Exception ignored) {
			// 컨테이너가 이미 종료된 경우 등. 재사용하지 않는 컨테이너는 함께 사라지므로 무시한다.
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
				.withEnv("MYSQL_ROOT_HOST", "%")
				// ~/.testcontainers.properties 에 testcontainers.reuse.enable=true 가 있을 때만 재사용된다.
				.withReuse(true);

			if (Boolean.parseBoolean(System.getProperty("insurance.test.mysql.tmpfs", "true"))) {
				// 테스트 DB는 버려지는 데이터다. 디스크 대신 메모리에 두고 내구성 관련 동기화를 끈다.
				// tmpfs는 O_DIRECT·native AIO를 지원하지 않으므로 해당 옵션도 함께 맞춘다.
				container.withTmpFs(Map.of("/var/lib/mysql", "rw"))
					.withCommand("--innodb-use-native-aio=0", "--innodb-flush-method=fsync",
						"--innodb-flush-log-at-trx-commit=0", "--innodb-doublewrite=OFF", "--skip-log-bin",
						"--max-connections=500");
			} else {
				container.withCommand("--skip-log-bin", "--max-connections=500");
			}

			container.start();

			Runtime.getRuntime()
				.addShutdownHook(new Thread(TestDatabase::dropCreatedDatabases, "insurance-test-database-cleanup"));

			return container;
		}
	}
}
