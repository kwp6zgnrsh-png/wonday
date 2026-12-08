package com.wonday.insurance.premium;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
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
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankHttpResponse;
import com.wonday.insurance.support.TestClocks;
import com.wonday.insurance.support.WonbankEnabledIntegrationTestSupport;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("보험료 직접 납부 API MySQL 통합 테스트")
class PremiumPaymentApiIntegrationTest extends WonbankEnabledIntegrationTestSupport {

	private static final String API = "/api/contracts/{contractId}/premium-payments/{installmentNumber}";

	private static final String BANK_POST = "/api/internal/premium-payments";

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String PASSWORD = "iadmin123";

	private static final String PASSWORD_HASH = "$2a$10$s16T37Lewkav3vXLW.L30u4XJZw3ZxdhwvsjGUt3p7TcA8MBV4xBG";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	private static final String OTHER_REF = "88888888-8888-4888-8888-888888888888";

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
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private PremiumBillCreationService creation;

	private long memberId;
	private long contractId;
	private String transactionRef;

	private MockHttpSession memberSession;
	private MockHttpSession otherSession;
	private MockHttpSession adminSession;

	// UNIQUE 제약과 충돌하지 않도록 테스트마다 합성 거래 ID를 생성한다.
	@BeforeEach
	void setUp() throws Exception {
		TestClocks.fix(clock, NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		String suffix = UUID.randomUUID().toString();

		// UNIQUE 制約と衝突しないテストごとの合成取引ID。
		transactionRef = UUID.randomUUID().toString();

		String workerLogin = "payment-worker-" + suffix;
		memberId = createMember(workerLogin, "WORKER");
		memberSession = login(workerLogin);

		String otherLogin = "payment-other-" + suffix;
		createMember(otherLogin, "WORKER");
		otherSession = login(otherLogin);

		String adminLogin = "payment-admin-" + suffix;
		createMember(adminLogin, "ADMIN");
		adminSession = login(adminLogin);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Payment API Product', 'Synthetic fixture', 'ACTIVE')
			""", "PAYMENT-" + suffix);

		LocalDateTime accepted = NOW.minusDays(1);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			)
			values (?, 1, ?, 'Synthetic terms', ?,
			        '[]', '{}', '{"coveragePeriod":"P1Y"}', '{}', '{}')
			""", productId, accepted, TERMS);

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		creation.createIfAbsent(memberId, contractId);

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

	@ParameterizedTest
	@ValueSource(longs = {0L, 3_000L, 11_600L})
	@DisplayName("꿀머니 선택을 수납 요청과 완료 응답에 반영하고 입력 생략 재요청에도 보존한다")
	void paysSelectedHoney(long honey) throws Exception {
		stubPostSuccess();
		payWithSelection("{\"honeyAmount\":" + honey + "}").andExpect(status().isOk())
			.andExpect(jsonPath("$.honeyAmount").value(honey))
			.andExpect(jsonPath("$.cashAmount").value(11_600L - honey));
		assertThat(row().get("honey_amount")).isEqualTo(honey);
		pay(memberSession).andExpect(status().isOk()).andExpect(jsonPath("$.honeyAmount").value(honey));
		long changed = honey == 0 ? 1L : 0L;
		payWithSelection("{\"honeyAmount\":" + changed + "}").andExpect(status().isConflict());
		verify(http, times(1)).post(eq(BANK_POST), anyString());
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "null", "[]", "{\"honeyAmount\":null}", "{\"honeyAmount\":-1}",
		"{\"honeyAmount\":11601}", "{\"honeyAmount\":1.0}", "{\"honeyAmount\":\"1\"}",
		"{\"honeyAmount\":0,\"amount\":1}"})
	@DisplayName("잘못된 선택 JSON은 출금 요청과 청구 변경 없이 거절한다")
	void rejectsInvalidSelectionBody(String body) throws Exception {
		Map<String, Object> before = row();
		payWithSelection(body).andExpect(status().isBadRequest());
		assertThat(row()).isEqualTo(before);
		verify(http, never()).post(eq(BANK_POST), anyString());
	}

	@Test
	@DisplayName("꿀머니 납부 응답이 유실되면 같은 사용액의 조회 결과로 완료한다")
	void recoversHoneyAfterTimeout() throws Exception {
		stubPostTimeout();
		stubFound(3_000L);
		payWithSelection("{\"honeyAmount\":3000}").andExpect(status().isOk())
			.andExpect(jsonPath("$.honeyAmount").value(3000)).andExpect(jsonPath("$.cashAmount").value(8600));
		assertThat(row().get("status")).isEqualTo("PAID");
	}

	@Test
	@DisplayName("총액이 같아도 이전 현금 조회 결과로 꿀머니 납부를 완료하지 않는다")
	void rejectsCashResultForHoneyAfterTimeout() throws Exception {
		stubPostTimeout();
		stubFound();
		payWithSelection("{\"honeyAmount\":3000}").andExpect(status().isAccepted());
		assertThat(row().get("status")).isEqualTo("CONFIRMING");
		assertThat(row().get("honey_amount")).isEqualTo(3_000L);
		assertThat(row().get("transaction_ref")).isNull();
	}

	@Test
	@DisplayName("별도 은행 세션 없이 보험 회원의 연결로 잔액을 조회한다")
	void readsHoneyBalanceFromOwnedConnection() throws Exception {
		doAnswer(invocation -> {
			assertOutsideTransaction();
			var body = (tools.jackson.databind.node.ObjectNode) objectMapper.readTree(invocation.<String>getArgument(1));
			assertThat(body.get("externalMemberId").asString()).isEqualTo(Long.toString(memberId));
			assertThat(body.get("accountRef").asString()).isEqualTo(ACCOUNT_REF);
			assertThat(body.get("scope").asString()).isEqualTo("PREMIUM_PAYMENT");
			body.put("balance", 8000L);
			return new WonbankHttpResponse(200, body.toString());
		}).when(http).post(eq("/api/internal/honey/balance"), anyString());
		mvc.perform(get("/api/banking/honey/balance").session(memberSession)).andExpect(status().isOk())
			.andExpect(jsonPath("$.balance").value(8000)).andExpect(header().string("Cache-Control", "no-store"));
		mvc.perform(get("/api/banking/honey/balance")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/banking/honey/balance").session(adminSession)).andExpect(status().isForbidden());
		mvc.perform(get("/api/banking/honey/balance").session(otherSession)).andExpect(status().isConflict());
		verify(http, times(1)).post(eq("/api/internal/honey/balance"), anyString());
	}

	@Test
	@DisplayName("조회 중 연결을 해제하면 이전 계좌의 잔액을 화면에 반환하지 않는다")
	void discardsHoneyAfterConcurrentUnlink() throws Exception {
		doAnswer(invocation -> {
			jdbc.update("update wonbank_account_link set unlinked_at=? where member_id=? and purpose='PREMIUM_PAYMENT'", NOW, memberId);
			var body = (tools.jackson.databind.node.ObjectNode) objectMapper.readTree(invocation.<String>getArgument(1));
			body.put("balance", 8000L);
			return new WonbankHttpResponse(200, body.toString());
		}).when(http).post(eq("/api/internal/honey/balance"), anyString());
		mvc.perform(get("/api/banking/honey/balance").session(memberSession)).andExpect(status().isConflict());
	}

	@ParameterizedTest
	@ValueSource(strings = {"CASH", "HONEY", "FUNDING"})
	@DisplayName("잔액 부족 뒤 충전하면 같은 스냅샷으로 완료하며 동의 교체를 요구하지 않는다")
	void retriesInsufficientBalanceWithoutResolvingGrant(String asset) throws Exception {
		java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
		doAnswer(invocation -> calls.getAndIncrement() == 0
			? new WonbankHttpResponse(409, "{\"code\":\"PREMIUM_PAYMENT_INSUFFICIENT_" + asset + "\"}")
			: postSuccess(invocation.getArgument(1))).when(http).post(eq(BANK_POST), anyString());
		stubMissing();
		payWithSelection("{\"honeyAmount\":3000}").andExpect(status().isAccepted())
			.andExpect(jsonPath("$.paymentErrorCode").value("WONBANK_PREMIUM_INSUFFICIENT_" + asset));
		Map<String, Object> before = row();
		assertThat(before.get("payment_attempt_number")).isEqualTo(1L);
		assertThat(before.get("grant_ref")).isEqualTo(GRANT_REF);
		assertThat(before.get("lease_token")).isNull();
		assertThat(before.get("next_attempt_at")).isEqualTo(NOW.plusSeconds(30));
		TestClocks.fix(clock, NOW.plusSeconds(31).toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		pay(memberSession).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.honeyAmount").value(3000)).andExpect(jsonPath("$.paymentErrorCode").isEmpty());
		ArgumentCaptor<String> requests = ArgumentCaptor.forClass(String.class);
		verify(http, times(2)).post(eq(BANK_POST), requests.capture());
		assertThat(requests.getAllValues().get(0)).isEqualTo(requests.getAllValues().get(1));
		assertThat(row().get("payment_attempt_number")).isEqualTo(1L);
		assertThat(row().get("requested_at")).isEqualTo(before.get("requested_at"));
		verify(http, never()).post(eq("/api/internal/premium-payments/resolve"), anyString());
	}

	private ResultActions payWithSelection(String body) throws Exception {
		return mvc.perform(post(API, contractId, 1).session(memberSession).with(csrf())
			.contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).content(body));
	}

	@Test
	@DisplayName("직접 납부 성공 시 트랜잭션 밖에서 원뱅킹을 호출하고 PAID를 저장한다")
	void paysPremium() throws Exception {
		stubPostSuccess();

		pay(memberSession).andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.amount").value(11600))
			.andExpect(jsonPath("$.transactionRef").value(transactionRef));

		assertThat(row().get("status")).isEqualTo("PAID");
		assertThat(row().get("transaction_ref")).isEqualTo(transactionRef);

		verify(http, times(1)).post(eq(BANK_POST), anyString());
		verify(http, never()).get(anyString());
	}

	@Test
	@DisplayName("완료된 회차의 재요청은 기존 결과를 반환하고 추가 출금하지 않는다")
	void repeatedRequestDoesNotPostAgain() throws Exception {
		stubPostSuccess();

		pay(memberSession).andExpect(status().isOk());

		Map<String, Object> before = row();

		pay(memberSession).andExpect(status().isOk()).andExpect(jsonPath("$.transactionRef").value(transactionRef));

		assertThat(row()).isEqualTo(before);

		verify(http, times(1)).post(eq(BANK_POST), anyString());
		verify(http, never()).get(anyString());
	}

	@Test
	@DisplayName("POST 시간 초과 후 조회에서 성공을 찾으면 PAID로 확정한다")
	void recoversSuccessAfterTimeout() throws Exception {
		stubPostTimeout();
		stubFound();

		pay(memberSession).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.transactionRef").value(transactionRef));

		verify(http, times(1)).post(eq(BANK_POST), anyString());
		verify(http, times(1)).get(queryPath());
	}

	@Test
	@DisplayName("첫 조회가 미발견이어도 다음 확인에서 성공을 찾으면 재출금하지 않는다")
	void recoversDelayedTransactionVisibility() throws Exception {
		stubPostTimeout();
		stubMissing();

		pay(memberSession).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("CONFIRMING"));

		assertThat(row().get("lease_token")).isNull();
		assertThat(row().get("transaction_ref")).isNull();

		makeRetryDue();
		stubFound();

		pay(memberSession).andExpect(status().isOk()).andExpect(jsonPath("$.transactionRef").value(transactionRef));

		verify(http, times(1)).post(eq(BANK_POST), anyString());
		verify(http, times(2)).get(queryPath());
	}

	@Test
	@DisplayName("현재 계좌 설정이 변경돼도 복구 POST는 원래 스냅샷을 사용한다")
	void retriesOriginalSnapshot() throws Exception {
		stubPostTimeout();
		stubMissing();

		pay(memberSession).andExpect(status().isAccepted());

		jdbc.update("""
			update wonbank_account_link
			set account_ref = ?, grant_ref = ?, version = version + 1
			where member_id = ? and purpose = 'PREMIUM_PAYMENT'
			""", OTHER_REF, OTHER_REF, memberId);

		makeRetryDue();
		stubPostSuccess();

		pay(memberSession).andExpect(status().isOk());

		ArgumentCaptor<String> payloads = ArgumentCaptor.forClass(String.class);

		verify(http, times(2)).post(eq(BANK_POST), payloads.capture());

		JsonNode first = objectMapper.readTree(payloads.getAllValues().get(0));
		JsonNode second = objectMapper.readTree(payloads.getAllValues().get(1));

		assertThat(second).isEqualTo(first);
		assertThat(second.get("grantRef").asString()).isEqualTo(GRANT_REF);

		assertThat(row().get("source_account_ref")).isEqualTo(ACCOUNT_REF);
	}

	@Test
	@DisplayName("첫 요청이 외부 응답을 기다리는 동안 두 번째 요청은 202로 대기한다")
	void concurrentRequestDoesNotPostTwice() throws Exception {
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);

		doAnswer(invocation -> {
			assertOutsideTransaction();
			entered.countDown();

			if (!release.await(10, TimeUnit.SECONDS)) {
				throw new IllegalStateException("합성 응답 대기 시간 초과");
			}

			return postSuccess(invocation.getArgument(1));
		}).when(http).post(eq(BANK_POST), anyString());

		try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
			Future<Integer> first = executor.submit(() -> pay(memberSession).andReturn().getResponse().getStatus());

			try {
				assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();

				pay(memberSession).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("CONFIRMING"));

				release.countDown();

				assertThat(first.get(20, TimeUnit.SECONDS)).isEqualTo(200);
			} finally {
				release.countDown();
				first.cancel(true);
				executor.shutdownNow();
			}
		}

		verify(http, times(1)).post(eq(BANK_POST), anyString());
		assertThat(row().get("status")).isEqualTo("PAID");
	}

	@Test
	@DisplayName("원뱅킹 성공 후 DB 완료 저장이 실패해도 재출금 없이 조회로 복구한다")
	void recoversAfterLocalCompletionFailure() throws Exception {
		stubPostSuccess();

		String triggerName = "fail_premium_api_" + UUID.randomUUID().toString().replace("-", "");

		jdbc.execute("""
			CREATE TRIGGER `%s`
			BEFORE UPDATE ON premium_bill
			FOR EACH ROW
			BEGIN
			    IF NEW.contract_id = %d AND NEW.status = 'PAID' THEN
			        SIGNAL SQLSTATE '45000'
			            SET MESSAGE_TEXT = 'synthetic api completion failure';
			    END IF;
			END
			""".formatted(triggerName, contractId));

		try {
			pay(memberSession).andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("PREMIUM_PAYMENT_STORAGE_UNAVAILABLE"));

			assertThat(row().get("status")).isEqualTo("CONFIRMING");
			assertThat(row().get("transaction_ref")).isNull();
		} finally {
			jdbc.execute("DROP TRIGGER IF EXISTS `" + triggerName + "`");
		}

		jdbc.update("""
			update premium_bill
			set lease_until = ?, version = version + 1
			where contract_id = ? and installment_number = 1
			""", NOW, contractId);

		stubFound();

		pay(memberSession).andExpect(status().isOk()).andExpect(jsonPath("$.transactionRef").value(transactionRef));

		verify(http, times(1)).post(eq(BANK_POST), anyString());
		verify(http, times(1)).get(queryPath());
	}

	@Test
	@DisplayName("다른 회원의 납부 요청은 외부 호출 전에 거절한다")
	void rejectsOtherMember() throws Exception {
		pay(otherSession).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"));

		verifyNoInteractions(http);
		assertThat(row().get("status")).isEqualTo("READY");
	}

	@Test
	@DisplayName("관리자와 비로그인 요청은 직접 납부할 수 없다")
	void rejectsUnauthorizedRoles() throws Exception {
		pay(adminSession).andExpect(status().isForbidden());

		mvc.perform(post(API, contractId, 1).with(csrf())).andExpect(status().isUnauthorized());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("로그인 상태라도 CSRF가 없으면 거절한다")
	void rejectsMissingCsrf() throws Exception {
		mvc.perform(post(API, contractId, 1).session(memberSession)).andExpect(status().isForbidden());

		verifyNoInteractions(http);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "01", "-1", "13", "1 0", "0x1"})
	@DisplayName("잘못된 회차는 다른 값으로 변환하지 않고 400으로 거절한다")
	void rejectsMalformedInstallment(String installment) throws Exception {
		mvc.perform(post(API, contractId, installment).session(memberSession).with(csrf()))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_PREMIUM_PAYMENT_REQUEST"));

		verifyNoInteractions(http);
	}

	@ParameterizedTest
	@ValueSource(strings = {"application/xml", "text/plain"})
	@DisplayName("지원하지 않는 응답 형식은 출금 전에 406으로 거절하고 청구를 변경하지 않는다")
	void rejectsUnsupportedAcceptBeforePayment(String accept) throws Exception {
		Map<String, Object> before = row();

		mvc.perform(
				post(API, contractId, 1).session(memberSession).with(csrf()).accept(MediaType.parseMediaType(accept)))
			.andExpect(status().isNotAcceptable());

		assertThat(row()).isEqualTo(before);
		assertThat(row().get("status")).isEqualTo("READY");
		assertThat(row().get("requested_at")).isNull();
		assertThat(row().get("transaction_ref")).isNull();

		verifyNoInteractions(http);
	}

	private ResultActions pay(MockHttpSession session) throws Exception {
		return mvc.perform(post(API, contractId, 1).session(session).with(csrf()).accept(MediaType.APPLICATION_JSON));
	}

	private void stubPostSuccess() {
		doAnswer(invocation -> postSuccess(invocation.getArgument(1))).when(http).post(eq(BANK_POST), anyString());
	}

	private WonbankHttpResponse postSuccess(String payload) {
		assertOutsideTransaction();

		JsonNode request = objectMapper.readTree(payload);

		assertThat(request.get("contractId").longValue()).isEqualTo(contractId);
		assertThat(request.get("installmentNumber").longValue()).isEqualTo(1L);
		assertThat(request.get("externalMemberId").asString()).isEqualTo(Long.toString(memberId));
		assertThat(request.get("amount").longValue()).isEqualTo(11_600L);
		assertThat(request.get("grantRef").asString()).isEqualTo(GRANT_REF);

		return new WonbankHttpResponse(200, objectMapper.writeValueAsString(
			Map.of("contractId", contractId, "installmentNumber", 1L, "transactionRef", transactionRef,
				"sourceAccountRef", ACCOUNT_REF, "insurerAccountRef", INSURER_REF, "amount", 11_600L, "currency", "KRW",
				"completedAt", NOW.atOffset(ZoneOffset.UTC).toString(),
				"honeyAmount", request.get("honeyAmount").longValue())));
	}

	private void stubPostTimeout() {
		doAnswer(invocation -> {
			assertOutsideTransaction();

			throw new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT);
		}).when(http).post(eq(BANK_POST), anyString());
	}

	private void stubFound() {
		stubFound(0L);
	}

	private void stubFound(long honeyAmount) {
		doAnswer(invocation -> {
			assertOutsideTransaction();

			Map<String, Object> body = new LinkedHashMap<>();
			body.put("transactionRef", transactionRef);
			body.put("transactionType", "PREMIUM");
			body.put("businessReference", "premium:" + contractId + ":1");
			body.put("sourceAccountRef", ACCOUNT_REF);
			body.put("destinationAccountRef", INSURER_REF);
			body.put("amount", 11_600L);
			body.put("honeyAmount", honeyAmount);
			body.put("currency", "KRW");
			body.put("status", "SUCCEEDED");
			body.put("failureCode", null);
			body.put("requestedAt", NOW.atOffset(ZoneOffset.UTC).toString());
			body.put("completedAt", NOW.atOffset(ZoneOffset.UTC).toString());

			return new WonbankHttpResponse(200, objectMapper.writeValueAsString(body));
		}).when(http).get(queryPath());
	}

	private void stubMissing() {
		doAnswer(invocation -> {
			assertOutsideTransaction();

			return new WonbankHttpResponse(404, """
				{
				  "code": "TRANSACTION_NOT_FOUND",
				  "message": "현재 조회 가능한 거래 기록이 없습니다."
				}
				""");
		}).when(http).get(queryPath());
	}

	private void makeRetryDue() {
		jdbc.update("""
			update premium_bill
			set next_attempt_at = ?, version = version + 1
			where contract_id = ? and installment_number = 1
			""", NOW, contractId);
	}

	private String queryPath() {
		return "/api/internal/transactions/premium-payments" + "?contractId=" + contractId + "&installmentNumber=1";
	}

	private Map<String, Object> row() {
		return jdbc.queryForMap("""
			select *
			from premium_bill
			where contract_id = ? and installment_number = 1
			""", contractId);
	}

	private void assertOutsideTransaction() {
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
	}

	private long createMember(String loginId, String role) {
		return insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, ?, 'Payment API Member', ?, 'DOMESTIC')
			""", loginId, PASSWORD_HASH, role);
	}

	private MockHttpSession login(String loginId) throws Exception {
		MvcResult result = mvc.perform(post("/api/auth/login").with(csrf())
			.contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(loginId, PASSWORD))).andExpect(status().isNoContent()).andReturn();

		return Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));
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