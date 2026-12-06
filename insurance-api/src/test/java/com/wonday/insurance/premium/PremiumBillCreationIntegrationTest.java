package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@DisplayName("보험료 12회 청구 생성 MySQL 통합 테스트")
class PremiumBillCreationIntegrationTest {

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

	private static final LocalDateTime ACCEPTED_AT_UTC = toUtc("2026-01-31T00:30:00.123456");

	@Autowired
	private PremiumBillCreationService service;

	@Autowired
	private JdbcTemplate jdbc;

	private long memberId;
	private long productVersionId;
	private long contractId;

	@BeforeEach
	void setUp() {
		String suffix = UUID.randomUUID().toString();

		memberId = createMember("premium-worker-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Premium Test Product', 'Synthetic fixture', 'ACTIVE')
			""", "PREMIUM-" + suffix);

		productVersionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			)
			values (
			    ?, 1, '2026-01-01',
			    'Synthetic premium terms', ?,
			    '[]', '{}', '{}', '{}', '{}'
			)
			""", productId, TERMS);

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, productVersionId, ACCEPTED_AT_UTC, ACCEPTED_AT_UTC, ACCEPTED_AT_UTC.plusYears(1));
	}

	@Test
	@DisplayName("12회 청구를 확정 금액과 한국 날짜 기준의 UTC 예정일로 저장한다")
	void createsTwelveBills() {
		List<PremiumBill> created = service.createIfAbsent(memberId, contractId);

		assertThat(created).hasSize(12);
		assertThat(created).extracting(PremiumBill::getInstallmentNumber)
			.containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);

		assertThat(created.subList(0, 11)).extracting(PremiumBill::getAmount).containsOnly(11_600L);

		assertThat(created.getLast().getAmount()).isEqualTo(11_400L);

		assertThat(created).extracting(PremiumBill::getStatus).containsOnly(PremiumBill.Status.READY);

		assertThat(created).extracting(PremiumBill::getCurrency).containsOnly("KRW");

		assertThat(count()).isEqualTo(12);

		assertThat(jdbc.queryForObject("""
			select sum(amount)
			from premium_bill
			where contract_id = ?
			""", Long.class, contractId)).isEqualTo(139_000L);

		assertThat(dueAt(1)).isEqualTo(ACCEPTED_AT_UTC);
		assertThat(dueAt(2)).isEqualTo(toUtc("2026-02-28T00:30:00.123456"));
		assertThat(dueAt(3)).isEqualTo(toUtc("2026-03-31T00:30:00.123456"));
		assertThat(dueAt(12)).isEqualTo(toUtc("2026-12-31T00:30:00.123456"));

		// 청구 생성만으로 자동 납부를 신청하지 않는다.
		assertThat(jdbc.queryForObject("""
			select count(*)
			from premium_auto_payment
			where contract_id = ?
			""", Long.class, contractId)).isZero();
	}

	@Test
	@DisplayName("재호출해도 기존 청구의 ID·금액·예정일·상태를 유지한다")
	void repeatedCreationPreservesBills() {
		service.createIfAbsent(memberId, contractId);

		List<Map<String, Object>> before = snapshot();

		service.createIfAbsent(memberId, contractId);

		assertThat(snapshot()).isEqualTo(before);
		assertThat(count()).isEqualTo(12);
	}

	@Test
	@DisplayName("상품 조건이 바뀌어도 이미 확정한 청구를 재계산하지 않는다")
	void preservesBillsAfterProductTermsChange() {
		service.createIfAbsent(memberId, contractId);

		List<Map<String, Object>> before = snapshot();

		// 기존 청구를 반환할 때는 새 조건으로 덮어쓰면 안 된다.
		jdbc.update("""
			update product_version
			set premium_terms = '{}'
			where id = ?
			""", productVersionId);

		service.createIfAbsent(memberId, contractId);

		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	@DisplayName("기존 계약이 종료돼도 생성된 청구를 재작성하지 않는다")
	void preservesExistingBillsForTerminatedContract() {
		service.createIfAbsent(memberId, contractId);

		List<Map<String, Object>> before = snapshot();

		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", contractId);

		service.createIfAbsent(memberId, contractId);

		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	@DisplayName("일부 회차가 없으면 자동 보완하지 않고 409로 거절한다")
	void rejectsIncompleteExistingSchedule() {
		service.createIfAbsent(memberId, contractId);

		jdbc.update("""
			delete from premium_bill
			where contract_id = ? and installment_number = 12
			""", contractId);

		List<Map<String, Object>> before = snapshot();

		assertBillingFailure(memberId, contractId, HttpStatus.CONFLICT, "PREMIUM_BILL_SCHEDULE_INCOMPLETE");

		assertThat(count()).isEqualTo(11);
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	@DisplayName("다른 회원의 계약에는 청구를 생성하지 못한다")
	void rejectsOtherMembersContract() {
		long otherMemberId = createMember("premium-other-" + UUID.randomUUID());

		assertBillingFailure(otherMemberId, contractId, HttpStatus.NOT_FOUND, "CONTRACT_NOT_FOUND");

		assertThat(count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"EXPIRED", "TERMINATED"})
	@DisplayName("활성 상태가 아닌 계약의 최초 청구 생성을 거절한다")
	void rejectsInactiveContract(String status) {
		jdbc.update("""
			update insurance_contract
			set status = ?
			where id = ?
			""", status, contractId);

		assertBillingFailure(memberId, contractId, HttpStatus.CONFLICT, "PREMIUM_BILL_CREATION_NOT_ALLOWED");

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("약관 동의가 없는 계약에는 청구를 생성하지 않는다")
	void rejectsUnacceptedTerms() {
		jdbc.update("""
			update insurance_contract
			set terms_accepted = false
			where id = ?
			""", contractId);

		assertBillingFailure(memberId, contractId, HttpStatus.CONFLICT, "PREMIUM_BILL_CREATION_NOT_ALLOWED");

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("보험료 조건이 불완전하면 청구를 생성하지 않는다")
	void rejectsInvalidProductTerms() {
		jdbc.update("""
			update product_version
			set premium_terms = '{}'
			where id = ?
			""", productVersionId);

		assertBillingFailure(memberId, contractId, HttpStatus.CONFLICT, "PREMIUM_BILLING_TERMS_UNAVAILABLE");

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("동일 계약의 동시 생성 요청은 같은 12개 청구를 반환한다")
	void serializesConcurrentCreation() throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<List<Long>> first = executor.submit(() -> createConcurrently(ready, start));
			Future<List<Long>> second = executor.submit(() -> createConcurrently(ready, start));

			try {
				assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
				start.countDown();

				List<Long> firstIds = first.get(20, TimeUnit.SECONDS);
				List<Long> secondIds = second.get(20, TimeUnit.SECONDS);

				assertThat(firstIds).hasSize(12);
				assertThat(secondIds).containsExactlyElementsOf(firstIds);
			} finally {
				start.countDown();
				first.cancel(true);
				second.cancel(true);
				executor.shutdownNow();
			}
		}

		assertThat(count()).isEqualTo(12);
	}

	@Test
	@DisplayName("6회차 INSERT가 실패하면 앞서 저장한 청구도 전부 롤백한다")
	void rollsBackAllBillsWhenInsertFails() {
		String triggerName = "fail_premium_" + UUID.randomUUID().toString().replace("-", "");

		jdbc.execute("""
			CREATE TRIGGER `%s`
			BEFORE INSERT ON premium_bill
			FOR EACH ROW
			BEGIN
			    IF NEW.contract_id = %d
			       AND NEW.installment_number = 6 THEN
			        SIGNAL SQLSTATE '45000'
			            SET MESSAGE_TEXT = 'synthetic premium insert failure';
			    END IF;
			END
			""".formatted(triggerName, contractId));

		try {
			assertThatThrownBy(() -> service.createIfAbsent(memberId, contractId)).rootCause()
				.isInstanceOfSatisfying(SQLException.class, exception -> {
					assertThat(exception.getSQLState()).isEqualTo("45000");
					assertThat(exception.getMessage()).contains("synthetic premium insert failure");
				});

			assertThat(count()).isZero();
		} finally {
			jdbc.execute("DROP TRIGGER IF EXISTS `" + triggerName + "`");
		}

		// 실패 원인을 제거하면 같은 계약으로 다시 생성할 수 있다.
		service.createIfAbsent(memberId, contractId);

		assertThat(count()).isEqualTo(12);
	}

	private List<Long> createConcurrently(CountDownLatch ready, CountDownLatch start) throws Exception {
		ready.countDown();

		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 실행 시작을 기다리지 못했습니다.");
		}

		return service.createIfAbsent(memberId, contractId).stream().map(PremiumBill::getId).toList();
	}

	private void assertBillingFailure(long ownerId, long targetContractId, HttpStatus expectedStatus,
		String expectedCode) {
		assertThatThrownBy(() -> service.createIfAbsent(ownerId, targetContractId)).isInstanceOfSatisfying(
			PremiumBillingException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(expectedStatus);
				assertThat(exception.getCode()).isEqualTo(expectedCode);
			});
	}

	private long count() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from premium_bill
			where contract_id = ?
			""", Long.class, contractId));
	}

	private LocalDateTime dueAt(int installmentNumber) {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select due_at
			from premium_bill
			where contract_id = ? and installment_number = ?
			""", LocalDateTime.class, contractId, installmentNumber));
	}

	private List<Map<String, Object>> snapshot() {
		return jdbc.queryForList("""
			select *
			from premium_bill
			where contract_id = ?
			order by installment_number
			""", contractId);
	}

	private long createMember(String loginId) {
		return insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Premium Test Member',
			        'WORKER', 'DOMESTIC')
			""", loginId);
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

	private static LocalDateTime toUtc(String koreaTime) {
		return LocalDateTime.parse(koreaTime)
			.atOffset(ZoneOffset.ofHours(9))
			.withOffsetSameInstant(ZoneOffset.UTC)
			.toLocalDateTime();
	}
}