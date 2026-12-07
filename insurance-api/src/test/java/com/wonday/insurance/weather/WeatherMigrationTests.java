package com.wonday.insurance.weather;

import static org.assertj.core.api.Assertions.assertThat;
import com.wonday.insurance.member.migration.V8__encrypt_legacy_member_identity;
import com.wonday.insurance.support.TestDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Tag("integration")
class WeatherMigrationTests {
	// Spring 컨텍스트 없이 공유 테스트 MySQL 서버에 직접 접속한다. 각 테스트는 임시 스키마를 만들고 지운다.
	private final DataSource dataSource = TestDatabase.serverDataSource();
	@Test void upgradePreservesExistingStationCoordinatesAndDoesNotEnableThemByGuessing() throws Exception {
		String schema="insurance_weather_migration_"+UUID.randomUUID().toString().replace("-","");
		HikariDataSource source=dataSource.unwrap(HikariDataSource.class);
		String url=source.getJdbcUrl().replaceFirst("/[^/?]+(?=\\?|$)","/"+schema);
		DataSource database=new DriverManagerDataSource(url,source.getUsername(),source.getPassword());
		try {
			migration(database,"9").migrate(); JdbcTemplate jdbc=new JdbcTemplate(database);
			jdbc.update("insert into weather_station (provider,station_code,name,latitude,longitude) values ('RDA','477802A001','Existing station',37.123456,127.123456)");
			var previous=jdbc.queryForMap("select id,provider,station_code,name,latitude,longitude from weather_station");
			var next=migration(database,"10"); assertThat(next.migrate().migrationsExecuted).isEqualTo(1);
			assertThat(jdbc.queryForMap("select id,provider,station_code,name,latitude,longitude from weather_station")).isEqualTo(previous);
			assertThat(jdbc.queryForObject("select count(*) from weather_station where enabled=0 and metadata_synced_at is null",Integer.class)).isEqualTo(1);
			assertThat(jdbc.queryForObject("select count(*) from weather_collection",Integer.class)).isZero();
			assertThat(next.migrate().migrationsExecuted).isZero();
		} finally {
			try(var connection=dataSource.getConnection();var statement=connection.createStatement()) {
				statement.execute("drop database if exists `"+schema+"`");
			}
		}
	}
	private Flyway migration(DataSource database,String target) {
		return Flyway.configure().dataSource(database).locations("classpath:db/migration")
			.javaMigrations(new V8__encrypt_legacy_member_identity()).target(target).load();
	}
	@Test void normalizationUpgradePreservesLegacyObservationsAndOriginalPayloads() throws Exception {
		String schema="insurance_test_womig_"+UUID.randomUUID().toString().replace("-","");
		HikariDataSource source=dataSource.unwrap(HikariDataSource.class);
		DataSource database=new DriverManagerDataSource(source.getJdbcUrl().replaceFirst("/[^/?]+(?=\\?|$)","/"+schema),source.getUsername(),source.getPassword());
		try {
			migration(database,"13").migrate();JdbcTemplate jdbc=new JdbcTemplate(database);
			assertThat(jdbc.queryForObject("select database()",String.class)).isEqualTo(schema);
			long station=jdbc.queryForObject("select id from weather_station where station_code='477802A001'",Long.class);
			jdbc.update("insert into weather_observation(station_id,observed_at,rainfall_mm,quality_status) values (?,'2026-11-26 23:00:00',12.3,'ORIGINAL')",station);
			jdbc.update("insert into weather_collection(station_code,observation_date,observation_count,payload_sha256,payload_pages_json,collected_at) values ('477802A001','2026-11-27',0,?,'[\"<empty/>\"]','2026-11-27 08:00:00')","a".repeat(64));
			var raw=jdbc.queryForMap("select * from weather_collection");var old=jdbc.queryForMap("select id,station_id,observed_at,rainfall_mm,quality_status,collected_at from weather_observation");
			var next=migration(database,"14");assertThat(next.migrate().migrationsExecuted).isEqualTo(1);
			assertThat(jdbc.queryForMap("select id,station_id,observed_at,rainfall_mm,quality_status,collected_at from weather_observation")).isEqualTo(old);
			assertThat(jdbc.queryForMap("select * from weather_collection")).isEqualTo(raw);
			assertThat(jdbc.queryForObject("select normalization_version from weather_observation",String.class)).isEqualTo("legacy");
			assertThat(jdbc.queryForObject("select source_collection_id from weather_observation",Long.class)).isNull();
			assertThat(jdbc.queryForObject("select count(*) from weather_collection_normalization",Long.class)).isZero();assertThat(next.migrate().migrationsExecuted).isZero();
			var observations=jdbc.queryForList("select * from weather_observation");
			var retryMigration=migration(database,"15");assertThat(retryMigration.migrate().migrationsExecuted).isEqualTo(1);
			assertThat(jdbc.queryForObject("select count(*) from weather_normalization_retry",Long.class)).isZero();
			assertThat(jdbc.queryForList("select * from weather_observation")).isEqualTo(observations);
			assertThat(jdbc.queryForMap("select * from weather_collection")).isEqualTo(raw);assertThat(retryMigration.migrate().migrationsExecuted).isZero();
		} finally {try(var connection=dataSource.getConnection();var statement=connection.createStatement()){statement.execute("drop database if exists `"+schema+"`");}}
	}
	@Test void fixedCatalogUpgradeSeedsAll24CoordinatesOnceAndKeepsExistingStationReferences() throws Exception {
		String schema="insurance_fixed_stations_"+UUID.randomUUID().toString().replace("-","");
		HikariDataSource source=dataSource.unwrap(HikariDataSource.class);
		DataSource database=new DriverManagerDataSource(source.getJdbcUrl().replaceFirst("/[^/?]+(?=\\?|$)","/"+schema),source.getUsername(),source.getPassword());
		try {
			migration(database,"11").migrate(); JdbcTemplate jdbc=new JdbcTemplate(database);
			jdbc.update("insert into weather_station (provider,station_code,name,latitude,longitude) values ('RDA','477802A001','Previous value',37,127)");
			long id=jdbc.queryForObject("select id from weather_station where station_code='477802A001'",Long.class);
			jdbc.update("insert into weather_observation (station_id,observed_at,quality_status) values (?,'2026-11-25 00:00:00','UNKNOWN')",id);
			var next=migration(database,"13"); assertThat(next.migrate().migrationsExecuted).isEqualTo(2);
			assertThat(jdbc.queryForObject("select count(*) from weather_station where provider='RDA' and enabled=1 and metadata_synced_at is not null",Integer.class)).isEqualTo(24);
			// V12의 최초 24개 적재는 보존한다. 현재 허용 목록에서 제외한 신북면의 기존 행도 삭제하지 않는다.
			assertThat(jdbc.queryForList("select station_code from weather_station",String.class))
				.hasSize(24).containsAll(new GyeonggiStations().names().keySet()).contains("487915A001");
			assertThat(jdbc.queryForObject("select id from weather_station where station_code='477802A001'",Long.class)).isEqualTo(id);
			assertThat(jdbc.queryForObject("select latitude from weather_station where id=?",java.math.BigDecimal.class,id)).isEqualByComparingTo("37.846217");
			assertThat(jdbc.queryForObject("select longitude from weather_station where id=?",java.math.BigDecimal.class,id)).isEqualByComparingTo("127.500637");
			assertThat(jdbc.queryForObject("select count(*) from weather_observation where station_id=?",Integer.class,id)).isEqualTo(1);
			assertThat(jdbc.queryForObject("select count(*) from claim_weather_station",Integer.class)).isZero();
			var seeded=jdbc.queryForList("select * from weather_station order by id");
			assertThat(next.migrate().migrationsExecuted).isZero();
			assertThat(jdbc.queryForList("select * from weather_station order by id")).isEqualTo(seeded);
		} finally { try(var connection=dataSource.getConnection();var statement=connection.createStatement()) { statement.execute("drop database if exists `"+schema+"`"); } }
	}
	@Test void upgradeFromV10PreservesOriginalsAndStartsWithoutInventedHistory() throws Exception {
		String schema="insurance_weather_jobs_"+UUID.randomUUID().toString().replace("-","");
		HikariDataSource source=dataSource.unwrap(HikariDataSource.class);
		DataSource database=new DriverManagerDataSource(source.getJdbcUrl().replaceFirst("/[^/?]+(?=\\?|$)","/"+schema),source.getUsername(),source.getPassword());
		try {
			migration(database,"10").migrate(); JdbcTemplate jdbc=new JdbcTemplate(database);
			jdbc.update("insert into weather_collection (station_code,observation_date,observation_count,payload_sha256,payload_pages_json,collected_at) values ('477802A001','2026-11-25',0,?,'[\"<empty/>\"]','2026-11-27 08:00:00')","a".repeat(64));
			var before=jdbc.queryForMap("select * from weather_collection");
			var next=migration(database,"11"); assertThat(next.migrate().migrationsExecuted).isEqualTo(1);
			assertThat(jdbc.queryForMap("select * from weather_collection")).isEqualTo(before);
			assertThat(jdbc.queryForObject("select count(*) from weather_collection_job",Integer.class)).isZero();
			assertThat(jdbc.queryForObject("select count(*) from weather_collection_attempt",Integer.class)).isZero();
			assertThat(next.migrate().migrationsExecuted).isZero();
		} finally { try(var connection=dataSource.getConnection();var statement=connection.createStatement()) { statement.execute("drop database if exists `"+schema+"`"); } }
	}
}
