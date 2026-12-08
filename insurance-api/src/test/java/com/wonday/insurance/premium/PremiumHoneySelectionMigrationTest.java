package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import com.wonday.insurance.member.migration.V8__encrypt_legacy_member_identity;
import com.wonday.insurance.support.TestDatabase;

@Tag("integration")
class PremiumHoneySelectionMigrationTest {
	@Test
	void existingAttemptsRemainCashOnlyAndMigrationIsIdempotent() {
		var testDatabase = TestDatabase.create("insurance_test_honey_upgrade_" + UUID.randomUUID().toString().replace("-", ""));
		var database = new DriverManagerDataSource(testDatabase.getJdbcUrl(), testDatabase.getUsername(), testDatabase.getPassword());
		migration(database, "35").migrate();
		var jdbc = new JdbcTemplate(database);
		jdbc.update("insert into member (id,login_id,password_hash,name,role,nationality_type) values (1,'honey-upgrade','hash','Worker','WORKER','DOMESTIC')");
		jdbc.update("insert into insurance_product (id,product_code,name,description,status) values (1,'HONEY','Product','Fixture','ACTIVE')");
		jdbc.update("""
			insert into product_version (id,product_id,version_no,sales_start_at,terms_text,premium_terms,
			eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json)
			values (1,1,1,'2026-12-01','Terms','{}','[]','{}','{}','{}','{}')
			""");
		jdbc.update("""
			insert into insurance_contract (id,member_id,product_version_id,terms_accepted,accepted_at,coverage_from,coverage_to,status)
			values (1,1,1,true,'2026-12-01','2026-12-01','2027-12-01','ACTIVE')
			""");
		jdbc.update("""
			insert into premium_bill (contract_id,installment_number,amount,currency,due_at,status,payment_attempt_number,created_at,updated_at)
			values (1,1,11600,'KRW','2026-12-01','READY',1,'2026-12-01','2026-12-01'),
			       (1,2,11600,'KRW','2026-12-01','READY',2,'2026-12-01','2026-12-01')
			""");
		jdbc.update("""
			insert into premium_bill (contract_id,installment_number,amount,currency,due_at,status,
			external_member_id,source_account_ref,grant_ref,requested_at,created_at,updated_at)
			values (1,3,11600,'KRW','2026-12-01','CONFIRMING','1',
			'22222222-2222-4222-8222-222222222222','33333333-3333-4333-8333-333333333333',
			'2026-12-01','2026-12-01','2026-12-01')
			""");
		jdbc.update("""
			insert into premium_bill (contract_id,installment_number,amount,currency,due_at,status,
			external_member_id,source_account_ref,grant_ref,requested_at,transaction_ref,insurer_account_ref,completed_at,
			created_at,updated_at)
			values (1,4,11600,'KRW','2026-12-01','PAID','1',
			'22222222-2222-4222-8222-222222222222','33333333-3333-4333-8333-333333333333','2026-12-01',
			'44444444-4444-4444-8444-444444444444','55555555-5555-4555-8555-555555555555',
			'2026-12-01','2026-12-01','2026-12-01')
			""");

		var next = migration(database, "36");
		assertThat(next.migrate().migrationsExecuted).isEqualTo(1);
		assertThat(jdbc.queryForObject("select honey_amount from premium_bill where installment_number=1", Long.class)).isNull();
		assertThat(jdbc.queryForList("select honey_amount from premium_bill where installment_number in (2,3,4) order by installment_number", Long.class))
			.containsExactly(0L, 0L, 0L);
		assertThat(next.migrate().migrationsExecuted).isZero();
		assertThat(jdbc.queryForObject("select count(*) from premium_bill", Integer.class)).isEqualTo(4);
	}

	private Flyway migration(javax.sql.DataSource database, String target) {
		return Flyway.configure().dataSource(database).locations("classpath:db/migration")
			.javaMigrations(new V8__encrypt_legacy_member_identity()).target(target).load();
	}
}
