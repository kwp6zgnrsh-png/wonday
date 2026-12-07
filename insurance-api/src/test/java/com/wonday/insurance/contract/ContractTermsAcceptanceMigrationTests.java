package com.wonday.insurance.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wonday.insurance.member.migration.V8__encrypt_legacy_member_identity;
import com.wonday.insurance.support.TestDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Tag("integration")
class ContractTermsAcceptanceMigrationTests {
	// Spring 컨텍스트 없이 공유 테스트 MySQL 서버에 직접 접속한다. 각 테스트는 임시 스키마를 만들고 지운다.
	private final DataSource dataSource = TestDatabase.serverDataSource();

	@Test void upgradeBackfillsAllExistingContractsOnceAndPreservesTheirStoredDetails() throws Exception {
		String schema="insurance_test_terms_"+UUID.randomUUID().toString().replace("-","");
		var source=dataSource.unwrap(HikariDataSource.class);
		var database=new DriverManagerDataSource(source.getJdbcUrl().replaceFirst("/[^/?]+(?=\\?|$)","/"+schema),source.getUsername(),source.getPassword());
		try {
			migration(database,"20").migrate(); var jdbc=new JdbcTemplate(database);
			assertThat(jdbc.queryForObject("select database()",String.class)).isEqualTo(schema);
			jdbc.update("insert into member(id,login_id,password_hash,name,role) values (1,'consent-migration','unused','Consent fixture','WORKER')");
			jdbc.update("insert into insurance_product(id,product_code,name,description,status) values (1,'CONSENT-MIGRATION','Existing product','Preserved description','ACTIVE')");
			jdbc.update("""
				insert into product_version(id,product_id,version_no,sales_start_at,terms_text,premium_terms,
				 eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json)
				values (1,1,1,'2026-01-01','Previously accepted terms','{}','[]','{}','{}','{}','{}')
				""");
			for (String status:new String[]{"ACTIVE","EXPIRED","TERMINATED"}) {
				jdbc.update("""
					insert into insurance_contract(member_id,product_version_id,accepted_at,coverage_from,coverage_to,status)
					values (1,1,'2026-02-01 01:02:03.123456','2026-02-01 01:02:03.123456','2027-02-01 01:02:03.123456',?)
					""",status);
			}
			String columns="select id,member_id,product_version_id,accepted_at,coverage_from,coverage_to,status from insurance_contract order by id";
			var before=jdbc.queryForList(columns);
			var next=migration(database,"21"); assertThat(next.migrate().migrationsExecuted).isEqualTo(1);
			assertThat(jdbc.queryForList(columns)).isEqualTo(before);
			assertThat(jdbc.queryForObject("select count(*) from insurance_contract where terms_accepted=1",Integer.class)).isEqualTo(3);
			assertThat(jdbc.queryForObject("select terms_text from product_version where id=1",String.class)).isEqualTo("Previously accepted terms");
			assertThat(jdbc.queryForObject("select is_nullable from information_schema.columns where table_schema=? and table_name='insurance_contract' and column_name='terms_accepted'",String.class,schema)).isEqualTo("NO");
			assertThat(jdbc.queryForObject("select count(*) from information_schema.columns where table_schema=? and table_name='insurance_contract' and column_name='terms_accepted_at'",Integer.class,schema)).isZero();
			// 보정 이후의 직접 INSERT는 동의를 추정하지 않으며, Flyway 재실행도 값을 덮어쓰지 않는다.
			jdbc.update("""
				insert into insurance_contract(member_id,product_version_id,accepted_at,coverage_from,coverage_to,status)
				values (1,1,'2026-03-01','2026-03-01','2027-03-01','ACTIVE')
				""");
			assertThat(next.migrate().migrationsExecuted).isZero();
			assertThat(jdbc.queryForObject("select count(*) from insurance_contract where terms_accepted=0",Integer.class)).isEqualTo(1);
			assertThat(jdbc.queryForObject("select count(*) from insurance_contract where terms_accepted=1",Integer.class)).isEqualTo(3);
		} finally {
			try(var connection=dataSource.getConnection();var statement=connection.createStatement()) {
				statement.execute("drop database if exists `"+schema+"`");
			}
		}
	}

	private Flyway migration(DataSource source,String target) {
		return Flyway.configure().dataSource(source).locations("classpath:db/migration")
			.javaMigrations(new V8__encrypt_legacy_member_identity()).target(target).load();
	}

	@Test void failedBackfillAfterCommittedColumnResumesAfterRepairWithoutAddingTheColumnAgain() throws Exception {
		String schema="insurance_test_terms_recovery_"+UUID.randomUUID().toString().replace("-","");
		var source=dataSource.unwrap(HikariDataSource.class);
		var database=new DriverManagerDataSource(source.getJdbcUrl().replaceFirst("/[^/?]+(?=\\?|$)","/"+schema),source.getUsername(),source.getPassword());
		try {
			migration(database,"20").migrate(); var jdbc=new JdbcTemplate(database);
			assertThat(jdbc.queryForObject("select database()",String.class)).isEqualTo(schema);
			jdbc.update("insert into member(id,login_id,password_hash,name,role) values (1,'consent-recovery','unused','Recovery fixture','WORKER')");
			jdbc.update("insert into insurance_product(id,product_code,name,description,status) values (1,'CONSENT-RECOVERY','Existing product','Preserved description','ACTIVE')");
			jdbc.update("""
				insert into product_version(id,product_id,version_no,sales_start_at,terms_text,premium_terms,
				 eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json)
				values (1,1,1,'2026-01-01','Previously accepted terms','{}','[]','{}','{}','{}','{}')
				""");
			for (String status:new String[]{"ACTIVE","EXPIRED","TERMINATED"})
				jdbc.update("insert into insurance_contract(member_id,product_version_id,accepted_at,coverage_from,coverage_to,status) values (1,1,'2026-02-01','2026-02-01','2027-02-01',?)",status);
			String columns="select id,member_id,product_version_id,accepted_at,coverage_from,coverage_to,status from insurance_contract order by id";
			var before=jdbc.queryForList(columns);
			// ADD COLUMN은 통과시키고 바로 뒤 UPDATE만 DB에서 실패시킨다.
			jdbc.execute("CREATE TRIGGER fail_terms_backfill BEFORE UPDATE ON insurance_contract FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Forced terms backfill failure'");
			var next=migration(database,"21");
			assertThatThrownBy(next::migrate).isInstanceOf(FlywayException.class);
			assertThat(jdbc.queryForObject("select count(*) from information_schema.columns where table_schema=? and table_name='insurance_contract' and column_name='terms_accepted'",Integer.class,schema)).isEqualTo(1);
			assertThat(jdbc.queryForObject("select count(*) from insurance_contract where terms_accepted=0",Integer.class)).isEqualTo(3);
			assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where version='21' and success=0",Integer.class)).isEqualTo(1);
			assertThatThrownBy(() -> migration(database,"21").migrate()).isInstanceOf(FlywayException.class);
			String history="select * from flyway_schema_history where version is null or version<>'21' order by installed_rank";
			var earlierHistory=jdbc.queryForList(history);
			// 문서의 복구 절차: 실패 원인 해소 → 동일 release/config로 repair → migrate.
			jdbc.execute("DROP TRIGGER fail_terms_backfill");
			next.repair();
			assertThat(next.migrate().migrationsExecuted).isEqualTo(1);
			assertThat(jdbc.queryForList(history)).isEqualTo(earlierHistory);
			assertThat(jdbc.queryForList(columns)).isEqualTo(before);
			assertThat(jdbc.queryForObject("select count(*) from insurance_contract where terms_accepted=1",Integer.class)).isEqualTo(3);
			assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where version='21' and success=1",Integer.class)).isEqualTo(1);
			jdbc.update("insert into insurance_contract(member_id,product_version_id,accepted_at,coverage_from,coverage_to,status) values (1,1,'2026-03-01','2026-03-01','2027-03-01','ACTIVE')");
			assertThat(jdbc.queryForObject("select count(*) from insurance_contract where terms_accepted=0",Integer.class)).isEqualTo(1);
			assertThat(next.migrate().migrationsExecuted).isZero();
		} finally {
			try(var connection=dataSource.getConnection();var statement=connection.createStatement()) {
				statement.execute("drop database if exists `"+schema+"`");
			}
		}
	}
}
