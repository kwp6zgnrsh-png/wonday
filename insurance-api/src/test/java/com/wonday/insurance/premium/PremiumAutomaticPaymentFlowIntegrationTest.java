package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankHttpClient;
import com.wonday.insurance.banking.WonbankHttpResponse;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=true", "insurance.wonbank.base-url=http://127.0.0.1:18084",
	"insurance.wonbank.service-token=automatic-payment-test-token", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "insurance.premium.auto-payment-enabled=false",
	"insurance.premium.confirmation-enabled=false", "insurance.premium.payment-lease-seconds=60",
	"insurance.premium.confirmation-retry-seconds=30", "insurance.premium.start-retry-seconds=300",
	"spring.rabbitmq.password=unused-test-password"})
@Import(PremiumAutomaticPaymentFlowIntegrationTest.FixedClockConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험료 자동출금 전체 흐름 MySQL 통합 테스트")
class PremiumAutomaticPaymentFlowIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String BANK_POST = "/api/internal/premium-payments";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	@Autowired
	private PremiumPaymentBatchService batches;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PremiumPaymentService paymentService;

	@Autowired
	private ObjectMapper objectMapper;

	private static final String RESOLUTION_PATH = "/api/internal/premium-payments/resolve";

	@MockitoBean
	private WonbankHttpClient http;

	private long memberId;
	private long productId;
	private long versionId;
	private long contractId;
	private long billId;

	private String transactionRef;

	@BeforeEach
	void setUp() {
		String suffix = UUID.randomUUID().toString();
		LocalDateTime accepted = NOW.minusDays(1);

		transactionRef = UUID.randomUUID().toString();

		memberId = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, 'unused-test-hash', 'Automatic Flow Member',
			        'WORKER', 'DOMESTIC')
			""", "automatic-flow-" + suffix);

		productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Automatic Flow Product', 'Synthetic fixture', 'ACTIVE')
			""", "AUTOMATIC-FLOW-" + suffix);

		versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			)
			values (?, 1, ?, 'Synthetic terms', '{}',
			        '[]', '{}', '{"coveragePeriod":"P1Y"}', '{}', '{}')
			""", productId, NOW.minusDays(2));

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		// 이미 생성된 청구를 대상으로 배치 실행을 검증한다.
		billId = insert("""
			insert into premium_bill (
			    contract_id, installment_number,
			    amount, currency, due_at, status,
			    created_at, updated_at, version
			)
			values (?, 1, 11600, 'KRW', ?, 'READY', ?, ?, 0)
			""", contractId, NOW.minusMinutes(1), accepted, accepted);

		// 납기보다 먼저 자동출금을 설정한 상태로 준비한다.
		insert("""
			insert into premium_auto_payment (
			    contract_id, enabled, enabled_at,
			    created_at, updated_at, version
			)
			values (?, true, ?, ?, ?, 0)
			""", contractId, accepted, accepted, accepted);

		long memberLinkId = insert("""
			insert into wonbank_member_link (
			    member_id, wonbank_link_id, wonbank_customer_ref,
			    linked_at, last_verified_at
			)
			values (?, ?, '11111111-1111-4111-8111-111111111111', ?, ?)
			""", memberId, memberId, accepted, accepted);

		insert("""
			insert into wonbank_account_link (
			    member_id, member_link_id, purpose,
			    account_ref, grant_ref, consent_version,
			    linked_at, verified_at
			)
			values (?, ?, 'PREMIUM_PAYMENT', ?, ?, 'v1', ?, ?)
			""", memberId, memberLinkId, ACCOUNT_REF, GRANT_REF, accepted, accepted);
	}

	@AfterEach
	void cleanUp() {
		// 테스트 전용 DB에서 이번 테스트가 만든 데이터만 정리한다.
		jdbc.update("delete from premium_auto_payment where contract_id = ?", contractId);
		jdbc.update("delete from premium_bill where contract_id = ?", contractId);
		jdbc.update("delete from insurance_contract where id = ?", contractId);
		jdbc.update("delete from wonbank_account_link where member_id = ?", memberId);
		jdbc.update("delete from wonbank_member_link where member_id = ?", memberId);
		jdbc.update("delete from product_version where id = ?", versionId);
		jdbc.update("delete from insurance_product where id = ?", productId);
		jdbc.update("delete from member where id = ?", memberId);
	}

	@Test
	@DisplayName("자동출금 배치가 성공 결과를 저장하고 반복 실행해도 다시 출금하지 않는다")
	void completesAutomaticPaymentOnce() {
		doAnswer(invocation -> {
			assertOutsideTransaction();

			return new WonbankHttpResponse(200, paymentJson());
		}).when(http).post(eq(BANK_POST), anyString());

		batches.processAutomaticPayments();

		assertThat(row().get("status")).isEqualTo("PAID");
		assertThat(row().get("transaction_ref")).isEqualTo(transactionRef);
		assertThat(row().get("insurer_account_ref")).isEqualTo(INSURER_REF);
		assertThat(row().get("lease_token")).isNull();
		assertThat(row().get("next_attempt_at")).isNull();

		Map<String, Object> completed = row();

		batches.processAutomaticPayments();
		batches.processConfirmations();

		assertThat(row()).isEqualTo(completed);

		verify(http, times(1)).post(eq(BANK_POST), anyString());
		verify(http, never()).get(anyString());
	}

	@Test
	@DisplayName("거절된 이전 시도를 정리한 뒤 새 계좌와 동의로 같은 회차를 납부한다")
	void retriesRejectedPaymentWithReplacementGrant() {
		String newAccountRef = "88888888-8888-4888-8888-888888888888";

		String newGrantRef = "77777777-7777-4777-8777-777777777777";

		when(http.get(anyString())).thenReturn(new WonbankHttpResponse(404, """
			{"code":"TRANSACTION_NOT_FOUND"}
			"""));

		when(http.post(eq(RESOLUTION_PATH), anyString())).thenAnswer(invocation -> {
			assertOutsideTransaction();

			return new WonbankHttpResponse(200, """
				{
				  "contractId": %d,
				  "installmentNumber": 1,
				  "attemptNumber": 1,
				  "status": "RETRY_ALLOWED",
				  "nextAttemptNumber": 2,
				  "payment": null
				}
				""".formatted(contractId));
		});

		when(http.post(eq(BANK_POST), anyString())).thenAnswer(invocation -> {
			assertOutsideTransaction();

			String body = invocation.getArgument(1);
			JsonNode request = objectMapper.readTree(body);

			if (request.get("attemptNumber").longValue() == 1L) {
				assertThat(request.get("grantRef").asString()).isEqualTo(GRANT_REF);

				return new WonbankHttpResponse(403, """
					{"code":"PREMIUM_PAYMENT_NOT_AUTHORIZED"}
					""");
			}

			assertThat(request.get("attemptNumber").longValue()).isEqualTo(2L);
			assertThat(request.get("grantRef").asString()).isEqualTo(newGrantRef);

			return new WonbankHttpResponse(200, paymentJson().replace(ACCOUNT_REF, newAccountRef));
		});

		// 새 동의가 없으면 이전 스냅샷을 유지한다.
		PremiumBillView first = paymentService.pay(memberId, contractId, 1);

		assertThat(first.status()).isEqualTo("CONFIRMING");
		assertThat(row().get("grant_ref")).isEqualTo(GRANT_REF);
		assertThat(row().get("last_error_code")).isEqualTo("WONBANK_NEW_GRANT_REQUIRED");
		assertThat(((Number)row().get("payment_attempt_number")).longValue()).isEqualTo(1L);

		// 새 동의 등록과 재확인 시각 도래를 테스트 데이터로 준비한다.
		jdbc.update("""
			update wonbank_account_link
			set account_ref = ?,
			    grant_ref = ?,
			    verified_at = ?,
			    linked_at = ?,
			    unlinked_at = null,
			    version = version + 1
			where member_id = ?
			  and purpose = 'PREMIUM_PAYMENT'
			""", newAccountRef, newGrantRef, NOW, NOW, memberId);

		jdbc.update("""
			update premium_bill
			set next_attempt_at = ?
			where id = ?
			""", NOW, billId);

		PremiumBillView paid = paymentService.pay(memberId, contractId, 1);

		assertThat(paid.status()).isEqualTo("PAID");
		assertThat(paid.transactionRef()).isEqualTo(transactionRef);

		assertThat(row().get("source_account_ref")).isEqualTo(newAccountRef);
		assertThat(row().get("grant_ref")).isEqualTo(newGrantRef);
		assertThat(((Number)row().get("payment_attempt_number")).longValue()).isEqualTo(2L);

		Map<String, Object> completed = row();

		paymentService.pay(memberId, contractId, 1);

		assertThat(row()).isEqualTo(completed);

		// 이전 요청 두 번과 새 시도 한 번. 완료 후 재요청은 추가 POST가 없다.
		verify(http, times(3)).post(eq(BANK_POST), anyString());
		verify(http, times(2)).post(eq(RESOLUTION_PATH), anyString());
	}

	@Test
	@DisplayName("정리 응답에서 기존 성공을 확인하면 새 시도를 시작하지 않는다")
	void completesExistingSuccessFromResolution() {
		when(http.post(eq(BANK_POST), anyString())).thenReturn(new WonbankHttpResponse(409, """
			{"code":"PREMIUM_PAYMENT_CONFLICT"}
			"""));

		when(http.get(anyString())).thenReturn(new WonbankHttpResponse(404, """
			{"code":"TRANSACTION_NOT_FOUND"}
			"""));

		when(http.post(eq(RESOLUTION_PATH), anyString())).thenAnswer(invocation -> {
			assertOutsideTransaction();

			return new WonbankHttpResponse(200, """
				{
				  "contractId": %d,
				  "installmentNumber": 1,
				  "attemptNumber": 1,
				  "status": "PAID",
				  "nextAttemptNumber": null,
				  "payment": %s
				}
				""".formatted(contractId, paymentJson()));
		});

		PremiumBillView result = paymentService.pay(memberId, contractId, 1);

		assertThat(result.status()).isEqualTo("PAID");
		assertThat(result.transactionRef()).isEqualTo(transactionRef);
		assertThat(((Number)row().get("payment_attempt_number")).longValue()).isEqualTo(1L);

		paymentService.pay(memberId, contractId, 1);

		verify(http, times(1)).post(eq(BANK_POST), anyString());
		verify(http, times(1)).post(eq(RESOLUTION_PATH), anyString());
	}

	@Test
	@DisplayName("정리 응답도 시간 초과이면 시도 번호와 기존 동의를 유지한다")
	void preservesOriginalAttemptWhenResolutionTimesOut() {
		when(http.post(eq(BANK_POST), anyString())).thenReturn(new WonbankHttpResponse(403, """
			{"code":"PREMIUM_PAYMENT_NOT_AUTHORIZED"}
			"""));

		when(http.get(anyString())).thenReturn(new WonbankHttpResponse(404, """
			{"code":"TRANSACTION_NOT_FOUND"}
			"""));

		when(http.post(eq(RESOLUTION_PATH), anyString())).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));

		PremiumBillView result = paymentService.pay(memberId, contractId, 1);

		assertThat(result.status()).isEqualTo("CONFIRMING");
		assertThat(row().get("grant_ref")).isEqualTo(GRANT_REF);
		assertThat(row().get("source_account_ref")).isEqualTo(ACCOUNT_REF);
		assertThat(row().get("last_error_code")).isEqualTo("WONBANK_TIMEOUT");

		assertThat(((Number)row().get("payment_attempt_number")).longValue()).isEqualTo(1L);
	}

	@Test
	@DisplayName("출금 응답이 불명확하면 확인을 예약하고 설정 해제 후에도 조회로 완료한다")
	void recoversUncertainPaymentAfterDisablingAutomaticPayment() {
		doAnswer(invocation -> {
			assertOutsideTransaction();

			throw new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT);
		}).when(http).post(eq(BANK_POST), anyString());

		doAnswer(invocation -> {
			assertOutsideTransaction();

			return new WonbankHttpResponse(404, """
				{"code":"TRANSACTION_NOT_FOUND"}
				""");
		}).when(http).get(anyString());

		batches.processAutomaticPayments();

		assertThat(row().get("status")).isEqualTo("CONFIRMING");
		assertThat(row().get("last_error_code")).isEqualTo("WONBANK_TIMEOUT");

		assertThat(jdbc.queryForObject("""
			select next_attempt_at
			from premium_bill
			where id = ?
			""", LocalDateTime.class, billId)).isEqualTo(NOW.plusSeconds(30));

		String originalGrantRef = (String)row().get("grant_ref");

		// 자동출금과 현재 계좌 설정을 해제하고 계약·역할도 변경한다.
		jdbc.update("""
			update premium_auto_payment
			set enabled = false, disabled_at = ?, updated_at = ?
			where contract_id = ?
			""", NOW, NOW, contractId);

		jdbc.update("""
			update wonbank_account_link
			set unlinked_at = ?
			where member_id = ?
			""", NOW, memberId);

		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", contractId);

		jdbc.update("""
			update member
			set role = 'ADMIN'
			where id = ?
			""", memberId);

		// 시간 대기 없이 재확인 시각이 도래한 상태를 준비한다.
		jdbc.update("""
			update premium_bill
			set next_attempt_at = ?
			where id = ?
			""", NOW, billId);

		when(http.get(anyString())).thenAnswer(invocation -> {
			assertOutsideTransaction();

			return new WonbankHttpResponse(200, transactionJson());
		});

		batches.processConfirmations();

		assertThat(row().get("status")).isEqualTo("PAID");
		assertThat(row().get("transaction_ref")).isEqualTo(transactionRef);
		assertThat(row().get("grant_ref")).isEqualTo(originalGrantRef);
		assertThat(row().get("next_attempt_at")).isNull();
		assertThat(row().get("lease_token")).isNull();

		// 결과 조회로 완료했으므로 POST를 다시 보내지 않는다.
		verify(http, times(1)).post(eq(BANK_POST), anyString());
		verify(http, times(2)).get(anyString());
	}

	@Test
	@DisplayName("출금 계좌가 없으면 원격 호출 없이 신규 출금 재시도를 예약한다")
	void schedulesStartRetryWithoutRemoteCall() {
		jdbc.update("""
			delete from wonbank_account_link
			where member_id = ?
			""", memberId);

		batches.processAutomaticPayments();

		assertThat(row().get("status")).isEqualTo("READY");
		assertThat(row().get("requested_at")).isNull();
		assertThat(row().get("last_error_code")).isEqualTo("WONBANK_PREMIUM_ACCOUNT_REQUIRED");

		assertThat(jdbc.queryForObject("""
			select next_attempt_at
			from premium_bill
			where id = ?
			""", LocalDateTime.class, billId)).isEqualTo(NOW.plusSeconds(300));

		Map<String, Object> deferred = row();

		batches.processAutomaticPayments();

		assertThat(row()).isEqualTo(deferred);
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("자동출금 설정 전에 납기가 지난 청구는 배치에서도 출금하지 않는다")
	void excludesPreviouslyOverdueBill() {
		jdbc.update("""
			update premium_auto_payment
			set enabled_at = ?, updated_at = ?
			where contract_id = ?
			""", NOW, NOW, contractId);

		Map<String, Object> before = row();

		batches.processAutomaticPayments();

		assertThat(row()).isEqualTo(before);
		verifyNoInteractions(http);
	}

	private void assertOutsideTransaction() {
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
	}

	private String paymentJson() {
		return """
			{
			  "contractId": %d,
			  "installmentNumber": 1,
			  "transactionRef": "%s",
			  "sourceAccountRef": "%s",
			  "insurerAccountRef": "%s",
			  "amount": 11600,
			  "currency": "KRW",
			  "completedAt": "2026-12-06T10:00:00+09:00"
			}
			""".formatted(contractId, transactionRef, ACCOUNT_REF, INSURER_REF);
	}

	private String transactionJson() {
		return """
			{
			  "transactionRef": "%s",
			  "transactionType": "PREMIUM",
			  "businessReference": "premium:%d:1",
			  "sourceAccountRef": "%s",
			  "destinationAccountRef": "%s",
			  "amount": 11600,
			  "currency": "KRW",
			  "status": "SUCCEEDED",
			  "failureCode": null,
			  "requestedAt": "2026-12-06T10:00:00+09:00",
			  "completedAt": "2026-12-06T10:00:00+09:00"
			}
			""".formatted(transactionRef, contractId, ACCOUNT_REF, INSURER_REF);
	}

	private Map<String, Object> row() {
		return jdbc.queryForMap("""
			select *
			from premium_bill
			where id = ?
			""", billId);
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

	/* kwp6zgnrsh */
	@TestConfiguration(proxyBeanMethods = false)
	static class FixedClockConfiguration {

		@Bean
		@Primary
		Clock premiumAutomaticFlowClock() {
			return Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		}
	}
}