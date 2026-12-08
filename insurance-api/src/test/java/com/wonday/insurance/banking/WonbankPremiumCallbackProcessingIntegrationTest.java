package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import com.wonday.insurance.support.IntegrationTestSupport;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("원뱅킹 보험료 콜백 결과 반영 MySQL 통합 테스트")
class WonbankPremiumCallbackProcessingIntegrationTest extends IntegrationTestSupport {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 3, 0);

	private static final long AMOUNT = 11_600L;

	@Autowired
	private WonbankCallbackReceiveService receivers;

	@Autowired
	private WonbankCallbackInboxProcessor processor;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper json;


	private long memberId;
	private long contractId;
	private long billId;

	private String sourceAccountRef;
	private String insurerRef;
	private String transactionRef;

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));

		sourceAccountRef = UUID.randomUUID().toString();
		insurerRef = UUID.randomUUID().toString();
		transactionRef = UUID.randomUUID().toString();

		createFixture();
	}

	@ParameterizedTest
	@ValueSource(longs = {3_000L, 11_600L})
	@DisplayName("새 버전 꿀머니 콜백은 같은 구성의 청구만 한 번 완료한다")
	void completesHoneyCallback(long honey) {
		jdbc.update("update premium_bill set honey_amount=? where id=?", honey, billId);
		String eventRef = UUID.randomUUID().toString();
		WonbankTransactionSucceededEvent event = new WonbankTransactionSucceededEvent(2, eventRef,
			"TRANSACTION_SUCCEEDED", NOW.minusSeconds(1).atOffset(ZoneOffset.UTC), "INSURANCE", transactionRef,
			"PREMIUM", "premium:" + contractId + ":1", sourceAccountRef, insurerRef, AMOUNT, "KRW", "SUCCEEDED",
			NOW.minusSeconds(1).atOffset(ZoneOffset.UTC), honey);
		receivers.receive(eventRef, json.writeValueAsString(event));
		long inboxId = Objects.requireNonNull(jdbc.queryForObject("select id from wonbank_callback_inbox where event_ref=?", Long.class, eventRef));
		assertThat(processor.process(inboxId)).isTrue();
		Map<String, Object> before = bill();
		assertThat(before.get("status")).isEqualTo("PAID");
		assertThat(before.get("honey_amount")).isEqualTo(honey);
		receivers.receive(eventRef, json.writeValueAsString(event));
		assertThat(processor.process(inboxId)).isTrue();
		assertThat(bill()).isEqualTo(before);
	}

	@Test
	@DisplayName("구형 현금 콜백을 꿀머니 청구에 적용하지 않는다")
	void rejectsCashCallbackForHoneyBill() {
		jdbc.update("update premium_bill set honey_amount=3000 where id=?", billId);
		long inboxId = receive(AMOUNT, sourceAccountRef, transactionRef);
		Map<String, Object> before = bill();
		assertThatThrownBy(() -> processor.process(inboxId)).isInstanceOf(IllegalArgumentException.class);
		assertThat(bill()).isEqualTo(before);
		assertThat(inboxStatus(inboxId)).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("수납 성공 콜백은 활성 선점 중에도 청구를 완료한다")
	void completesPremiumPayment() {
		long inboxId = receive(AMOUNT, sourceAccountRef, transactionRef);

		assertThat(processor.process(inboxId)).isTrue();

		Map<String, Object> saved = bill();

		assertThat(saved.get("status")).isEqualTo("PAID");
		assertThat(saved.get("transaction_ref")).isEqualTo(transactionRef);
		assertThat(saved.get("insurer_account_ref")).isEqualTo(insurerRef);
		assertThat(saved.get("lease_token")).isNull();
		assertThat(saved.get("lease_until")).isNull();
		assertThat(saved.get("next_attempt_at")).isNull();

		assertThat(jdbc.queryForObject("""
			select completed_at
			from premium_bill
			where id = ?
			""", LocalDateTime.class, billId)).isEqualTo(NOW.minusSeconds(1));

		assertThat(inboxStatus(inboxId)).isEqualTo("PROCESSED");
	}

	@Test
	@DisplayName("다른 이벤트 ID로 같은 성공 결과가 와도 청구와 버전을 유지한다")
	void acceptsDuplicateSuccessWithoutMutation() {
		long first = receive(AMOUNT, sourceAccountRef, transactionRef);

		assertThat(processor.process(first)).isTrue();

		Map<String, Object> before = bill();

		long second = receive(AMOUNT, sourceAccountRef, transactionRef);

		assertThat(processor.process(second)).isTrue();

		assertThat(bill()).isEqualTo(before);
		assertThat(inboxStatus(first)).isEqualTo("PROCESSED");
		assertThat(inboxStatus(second)).isEqualTo("PROCESSED");
	}

	@Test
	@DisplayName("청구 금액과 다른 콜백은 반영하지 않고 수신함에 유지한다")
	void rejectsDifferentAmount() {
		long inboxId = receive(AMOUNT + 1L, sourceAccountRef, transactionRef);

		Map<String, Object> before = bill();

		assertThatThrownBy(() -> processor.process(inboxId)).isInstanceOf(IllegalArgumentException.class);

		assertThat(bill()).isEqualTo(before);
		assertThat(inboxStatus(inboxId)).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("최초 출금 계좌와 다른 콜백은 반영하지 않는다")
	void rejectsDifferentSourceAccount() {
		long inboxId = receive(AMOUNT, UUID.randomUUID().toString(), transactionRef);

		Map<String, Object> before = bill();

		assertThatThrownBy(() -> processor.process(inboxId)).isInstanceOf(IllegalArgumentException.class);

		assertThat(bill()).isEqualTo(before);
		assertThat(inboxStatus(inboxId)).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("이미 완료된 청구에 다른 거래 결과를 덮어쓰지 않는다")
	void rejectsDifferentTransactionAfterCompletion() {
		long first = receive(AMOUNT, sourceAccountRef, transactionRef);

		processor.process(first);

		Map<String, Object> before = bill();

		long conflicting = receive(AMOUNT, sourceAccountRef, UUID.randomUUID().toString());

		assertThatThrownBy(() -> processor.process(conflicting)).isInstanceOf(IllegalStateException.class);

		assertThat(bill()).isEqualTo(before);
		assertThat(inboxStatus(conflicting)).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("회원 역할과 계약 상태가 바뀌어도 이미 발생한 수납 성공을 저장한다")
	void storesSuccessAfterRoleAndContractChange() {
		long inboxId = receive(AMOUNT, sourceAccountRef, transactionRef);

		jdbc.update("""
			update member
			set role = 'ADMIN'
			where id = ?
			""", memberId);

		jdbc.update("""
			update insurance_contract
			set status = 'EXPIRED',
			    coverage_to = ?
			where id = ?
			""", NOW, contractId);

		assertThat(processor.process(inboxId)).isTrue();

		assertThat(bill().get("status")).isEqualTo("PAID");
		assertThat(inboxStatus(inboxId)).isEqualTo("PROCESSED");
	}

	@Test
	@DisplayName("수신함 완료 저장 실패 시 청구·선점·버전까지 롤백한다")
	void rollsBackWhenInboxUpdateFails() {
		long inboxId = receive(AMOUNT, sourceAccountRef, transactionRef);

		Map<String, Object> before = bill();

		String triggerName = "fail_premium_callback_" + UUID.randomUUID().toString().replace("-", "");

		jdbc.execute("""
			CREATE TRIGGER %s
			BEFORE UPDATE ON wonbank_callback_inbox
			FOR EACH ROW
			BEGIN
			    IF NEW.id = %d
			       AND NEW.status = 'PROCESSED' THEN
			        SIGNAL SQLSTATE '45000'
			            SET MESSAGE_TEXT = 'forced-premium-callback-failure';
			    END IF;
			END
			""".formatted(triggerName, inboxId));

		try {
			assertThatThrownBy(() -> processor.process(inboxId)).isInstanceOf(RuntimeException.class)
				.hasStackTraceContaining("forced-premium-callback-failure");

			assertThat(bill()).isEqualTo(before);
			assertThat(inboxStatus(inboxId)).isEqualTo("PENDING");
		} finally {
			jdbc.execute("DROP TRIGGER IF EXISTS " + triggerName);
		}

		assertThat(processor.process(inboxId)).isTrue();

		assertThat(bill().get("status")).isEqualTo("PAID");
		assertThat(inboxStatus(inboxId)).isEqualTo("PROCESSED");
	}

	@Test
	@DisplayName("같은 수납 결과의 동시 콜백은 청구 완료를 한 번만 반영한다")
	void handlesConcurrentSuccessEvents() throws Exception {
		long first = receive(AMOUNT, sourceAccountRef, transactionRef);

		long second = receive(AMOUNT, sourceAccountRef, transactionRef);

		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<Boolean> firstResult = executor.submit(() -> {
				await(start);
				return processor.process(first);
			});

			Future<Boolean> secondResult = executor.submit(() -> {
				await(start);
				return processor.process(second);
			});

			start.countDown();

			assertThat(firstResult.get(20, TimeUnit.SECONDS)).isTrue();
			assertThat(secondResult.get(20, TimeUnit.SECONDS)).isTrue();

			assertThat(bill().get("status")).isEqualTo("PAID");
			assertThat(bill().get("transaction_ref")).isEqualTo(transactionRef);

			// 생성 시 버전 0에서 실제 완료 변경 한 번만 발생한다.
			assertThat(((Number)bill().get("version")).longValue()).isEqualTo(1L);

			assertThat(inboxStatus(first)).isEqualTo("PROCESSED");
			assertThat(inboxStatus(second)).isEqualTo("PROCESSED");
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private long receive(long amount, String sourceAccount, String transaction) {
		String eventRef = UUID.randomUUID().toString();

		WonbankTransactionSucceededEvent event = new WonbankTransactionSucceededEvent(1, eventRef,
			"TRANSACTION_SUCCEEDED", NOW.minusSeconds(1).atOffset(ZoneOffset.UTC), "INSURANCE", transaction, "PREMIUM",
			"premium:" + contractId + ":1", sourceAccount, insurerRef, amount, "KRW", "SUCCEEDED",
			NOW.minusSeconds(1).atOffset(ZoneOffset.UTC));

		receivers.receive(eventRef, json.writeValueAsString(event));

		return Objects.requireNonNull(jdbc.queryForObject("""
			select id
			from wonbank_callback_inbox
			where event_ref = ?
			""", Long.class, eventRef));
	}

	private Map<String, Object> bill() {
		return jdbc.queryForMap("""
			select *
			from premium_bill
			where id = ?
			""", billId);
	}

	private String inboxStatus(long inboxId) {
		return jdbc.queryForObject("""
			select status
			from wonbank_callback_inbox
			where id = ?
			""", String.class, inboxId);
	}

	private void await(CountDownLatch start) throws InterruptedException {
		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 실행 대기 시간 초과");
		}
	}

	private void createFixture() {
		String suffix = UUID.randomUUID().toString();
		LocalDateTime accepted = NOW.minusDays(1);

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name, role, nationality_type
			) values (
			    ?, 'unused-test-hash', '보험료 콜백 테스트 회원',
			    'WORKER', 'DOMESTIC'
			)
			""", "premium-callback-" + suffix);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			) values (
			    ?, '보험료 콜백 테스트 상품', '테스트 전용', 'ACTIVE'
			)
			""", "premium-callback-" + suffix);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms, eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			) values (
			    ?, 1, ?, '테스트 약관', '{}', '[]',
			    '{}', '{}', '{}', '{}'
			)
			""", productId, accepted);

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id, terms_accepted,
			    accepted_at, coverage_from, coverage_to, status
			) values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		billId = insert("""
				insert into premium_bill (
				    contract_id, installment_number, amount, currency,
				    due_at, status,
				    external_member_id, source_account_ref,
				    grant_ref, requested_at,
				    lease_token, lease_until,
				    created_at, updated_at
				) values (
				    ?, 1, ?, 'KRW', ?, 'CONFIRMING',
				    ?, ?, ?, ?, ?, ?, ?, ?
				)
				""", contractId, AMOUNT, accepted, Long.toString(memberId), sourceAccountRef, UUID.randomUUID().toString(),
			NOW.minusMinutes(1), UUID.randomUUID().toString(), NOW.plusMinutes(1), accepted, NOW.minusMinutes(1));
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