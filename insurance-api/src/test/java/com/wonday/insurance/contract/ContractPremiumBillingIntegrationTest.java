package com.wonday.insurance.contract;

import static org.assertj.core.api.Assertions.*;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import com.wonday.insurance.member.NationalityType;
import com.wonday.insurance.platform.FarmPlatformClient.VerifiedWorker;
import com.wonday.insurance.platform.WorkerIdentity;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "insurance.farm.consent-version=farm-platform-v1",
	"spring.rabbitmq.password=unused-test-password"})
@DisplayName("계약 가입과 보험료 청구 생성 원자성 MySQL 통합 테스트")
class ContractPremiumBillingIntegrationTest {

	private static final String TERMS = """
		{
		  "amount": 139000,
		  "currency": "KRW",
		  "billingPeriod": "ANNUAL",
		  "coveragePeriod": "P1Y",
		  "status": "PROJECT_CONFIRMED",
		  "installments": {
		    "count": 12,
		    "regularCount": 11,
		    "regularAmount": 11600,
		    "finalAmount": 11400,
		    "interval": "P1M"
		  }
		}
		""";

	@Autowired
	private ContractWriter writer;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Clock clock;

	private long memberId;
	private long productVersionId;

	@BeforeEach
	void setUp() {
		String suffix = UUID.randomUUID().toString();

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Synthetic Worker',
			        'WORKER', 'DOMESTIC')
			""", "contract-premium-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Premium Enrollment Product',
			        'Synthetic fixture', 'ACTIVE')
			""", "PREMIUM-" + suffix);

		productVersionId = insert("""
			insert into product_version (
			    product_id, version_no,
			    sales_start_at, terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			)
			values (
			    ?, 1, ?, 'Synthetic terms', ?,
			    '[]', '{}', '{"coveragePeriod":"P1Y"}',
			    '{}', '{}'
			)
			""", productId, nowUtc().minusDays(1), TERMS);
	}

	@Test
	@DisplayName("가입 성공 시 계약·회원 본인정보·농업 연결·12회 청구를 함께 저장한다")
	void commitsContractAndBillsTogether() {
		long contractId = enroll();

		assertThat(contractCount()).isEqualTo(1);
		assertThat(platformLinkCount()).isEqualTo(1);
		assertThat(billCount()).isEqualTo(12);

		assertThat(jdbc.queryForObject("""
			select sum(amount)
			from premium_bill
			where contract_id = ?
			""", Long.class, contractId)).isEqualTo(139_000L);

		assertThat(jdbc.queryForObject("""
			select count(*)
			from premium_bill
			where contract_id = ? and status = 'READY'
			""", Long.class, contractId)).isEqualTo(12L);

		Map<String, Object> contact = memberContact();

		assertThat(contact.get("phone")).isEqualTo("01000000000");
		assertThat(contact.get("identity_type")).isEqualTo("RESIDENT_REGISTRATION_NUMBER");
		assertThat(contact.get("identity_number_ciphertext")).isNotNull();
		assertThat(contact.get("resident_registration_number")).isNull();

		LocalDateTime acceptedAt = jdbc.queryForObject("""
			select accepted_at
			from insurance_contract
			where id = ?
			""", LocalDateTime.class, contractId);

		LocalDateTime firstDueAt = jdbc.queryForObject("""
			select due_at
			from premium_bill
			where contract_id = ? and installment_number = 1
			""", LocalDateTime.class, contractId);

		assertThat(firstDueAt).isEqualTo(acceptedAt);

		assertThat(jdbc.queryForObject("""
			select count(*)
			from premium_auto_payment
			where contract_id = ?
			""", Long.class, contractId)).isZero();
	}

	@Test
	@DisplayName("청구 INSERT 실패 시 계약·회원 변경·농업 연결을 모두 롤백한다")
	void rollsBackEnrollmentWhenBillInsertFails() {
		Map<String, Object> beforeContact = memberContact();

		String triggerName = "fail_enroll_bill_" + UUID.randomUUID().toString().replace("-", "");

		jdbc.execute("""
			CREATE TRIGGER `%s`
			BEFORE INSERT ON premium_bill
			FOR EACH ROW
			BEGIN
			    IF NEW.installment_number = 6
			       AND EXISTS (
			           SELECT 1
			           FROM insurance_contract
			           WHERE id = NEW.contract_id
			             AND member_id = %d
			       ) THEN
			        SIGNAL SQLSTATE '45000'
			            SET MESSAGE_TEXT = 'synthetic enrollment billing failure';
			    END IF;
			END
			""".formatted(triggerName, memberId));

		try {
			assertThatThrownBy(this::enroll).rootCause().isInstanceOfSatisfying(SQLException.class, exception -> {
				assertThat(exception.getSQLState()).isEqualTo("45000");
				assertThat(exception.getMessage()).contains("synthetic enrollment billing failure");
			});

			assertThat(contractCount()).isZero();
			assertThat(platformLinkCount()).isZero();
			assertThat(billCount()).isZero();
			assertThat(memberContact()).isEqualTo(beforeContact);
		} finally {
			jdbc.execute("DROP TRIGGER IF EXISTS `" + triggerName + "`");
		}

		// 실패 원인 제거 후 다시 가입할 수 있어야 한다.
		long contractId = enroll();

		assertThat(contractId).isPositive();
		assertThat(contractCount()).isEqualTo(1);
		assertThat(platformLinkCount()).isEqualTo(1);
		assertThat(billCount()).isEqualTo(12);
	}

	private long enroll() {
		WorkerIdentity identity = new WorkerIdentity("Synthetic Worker", "01000000000", NationalityType.DOMESTIC,
			"0000000000000");

		ContractEnrollmentRequest request = new ContractEnrollmentRequest(productVersionId, true, true,
			"farm-platform-v1", identity);

		VerifiedWorker verifiedWorker = new VerifiedWorker(memberId, "Synthetic Worker", "01000000000",
			NationalityType.DOMESTIC);

		return writer.create(memberId, request, verifiedWorker);
	}

	private Map<String, Object> memberContact() {
		return jdbc.queryForMap("""
			select name, phone, nationality_type,
			       identity_type, identity_number_ciphertext,
			       resident_registration_number
			from member
			where id = ?
			""", memberId);
	}

	private long contractCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from insurance_contract
			where member_id = ?
			""", Long.class, memberId));
	}

	private long platformLinkCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from platform_link
			where member_id = ?
			""", Long.class, memberId));
	}

	private long billCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from premium_bill bill
			join insurance_contract contract
			  on contract.id = bill.contract_id
			where contract.member_id = ?
			""", Long.class, memberId));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private long insert(String sql, Object... values) {
		GeneratedKeyHolder holder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

			for (int index = 0; index < values.length; index++) {
				statement.setObject(index + 1, values[index]);
			}

			return statement;
		}, holder);

		return Objects.requireNonNull(holder.getKey()).longValue();
	}
}