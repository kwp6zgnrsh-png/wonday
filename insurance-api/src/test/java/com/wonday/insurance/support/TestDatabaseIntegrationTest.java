package com.wonday.insurance.support;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Objects;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import com.zaxxer.hikari.HikariDataSource;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = {
	"spring.datasource.url=" + "jdbc:mysql://127.0.0.1:1/" + "insurance_test_probe_${random.uuid}"
		+ "?createDatabaseIfNotExist=true", "spring.datasource.username=must-not-be-used",
	"spring.datasource.password=must-not-be-used", "insurance.assessment.enabled=false",
	"insurance.wonbank.enabled=false", "insurance.farm.polling.enabled=false",
	"spring.rabbitmq.password=unused-test-password"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험 공유 MySQL Testcontainers 통합 테스트")
class TestDatabaseIntegrationTest {

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	@DisplayName("기존 접속 주소와 계정을 덮어쓰고 임시 MySQL에 마이그레이션한다")
	void connectsToTemporaryContainer() throws Exception {
		HikariDataSource source = dataSource.unwrap(HikariDataSource.class);

		URI uri = jdbcUri(source.getJdbcUrl());

		assertThat(uri.getPort()).isPositive();
		assertThat(uri.getPort()).isNotEqualTo(1);
		assertThat(source.getUsername()).isEqualTo("root");
		assertThat(source.getPassword()).isNotEqualTo("must-not-be-used");

		String database = jdbc.queryForObject("select database()", String.class);

		assertThat(database).matches("insurance_test_probe_[0-9a-fA-F-]{36}");
		assertThat(uri.getPath()).isEqualTo("/" + database);

		String version = jdbc.queryForObject("select version()", String.class);

		assertThat(version).startsWith("8.4.");

		Long memberTableCount = jdbc.queryForObject("""
			select count(*)
			from information_schema.tables
			where table_schema = database()
			  and table_name = 'member'
			""", Long.class);

		assertThat(memberTableCount).isEqualTo(1L);

		Integer latestMigration = jdbc.queryForObject("""
			select max(cast(version as unsigned))
			from flyway_schema_history
			where success = true
			  and version is not null
			""", Integer.class);

		assertThat(Objects.requireNonNull(latestMigration)).isGreaterThanOrEqualTo(26);
	}

	@Test
	@DisplayName("추가 테스트 DB도 같은 컨테이너를 사용하되 별도 DB로 격리된다")
	void sharesContainerAndSeparatesDatabases() throws Exception {
		HikariDataSource source = dataSource.unwrap(HikariDataSource.class);

		String databaseName = "insurance_test_shared_" + UUID.randomUUID().toString().replace("-", "");

		TestDatabase another = TestDatabase.create(databaseName);

		URI firstUri = jdbcUri(source.getJdbcUrl());
		URI secondUri = jdbcUri(another.getJdbcUrl());

		assertThat(secondUri.getHost()).isEqualTo(firstUri.getHost());
		assertThat(secondUri.getPort()).isEqualTo(firstUri.getPort());
		assertThat(secondUri.getPath()).isNotEqualTo(firstUri.getPath());

		try (Connection connection = DriverManager.getConnection(another.getJdbcUrl(), another.getUsername(),
			another.getPassword()); Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(
			"select database()")) {
			assertThat(result.next()).isTrue();
			assertThat(result.getString(1)).isEqualTo(databaseName);
		}
	}

	private URI jdbcUri(String jdbcUrl) {
		return URI.create(jdbcUrl.substring("jdbc:".length()));
	}
}