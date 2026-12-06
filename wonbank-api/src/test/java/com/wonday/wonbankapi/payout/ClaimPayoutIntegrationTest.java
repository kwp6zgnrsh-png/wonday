package com.wonday.wonbankapi.payout;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.outbox.dto.TransactionSucceededEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutRequest;
import com.wonday.wonbankapi.payout.entity.ClaimPayoutControl;
import com.wonday.wonbankapi.payout.repository.ClaimPayoutControlRepository;
import com.wonday.wonbankapi.payout.service.ClaimPayoutControlService;
import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Tag("integration")
@DisplayName("보험 서버 보험금 지급 API 통합 테스트")
class ClaimPayoutIntegrationTest {

	private static final String URL = "/api/internal/claim-payouts";

	private static final String INSURANCE_TOKEN = "payout-insurance-test-token";
	private static final String FARM_TOKEN = "payout-farm-test-token";

	private static final String INSURER_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_claim_payout_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
		properties.add("wonbank.account.bank-code", () -> "020");

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> "");

		properties.add("wonbank.insurer.operating-account-ref", () -> INSURER_REF);
		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);
		properties.add("wonbank.member-link.farm-service-token", () -> FARM_TOKEN);

		properties.add("wonbank.outbox.enabled", () -> false);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private ExternalMemberLinkRepository links;

	@Autowired
	private AccountAccessGrantRepository grants;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private Clock clock;

	@Autowired
	private ClaimPayoutControlRepository payoutControls;

	@MockitoSpyBean
	private BankEntryRepository entries;

	@MockitoSpyBean
	private ClaimPayoutControlService controlService;

	@MockitoSpyBean
	private OutboxEventRepository events;

	@MockitoSpyBean
	private TransactionOutboxService outboxService;

	private Long insurerAccountId;
	private Recipient firstRecipient;
	private Recipient secondRecipient;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		payoutControls.deleteAll();
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("insurer01", passwordEncoder.encode("TestPassword123!"), "테스트 보험사",
				"0212345678", nowUtc().minusDays(1)));

		String insurerNumber = "1005123456789";

		BankAccount insurerAccount = BankAccount.openInsurerOperatingAccount(insurer, "020",
			crypto.encrypt("020", insurerNumber), crypto.fingerprint("020", insurerNumber), "6789",
			nowUtc().minusDays(1));

		ReflectionTestUtils.setField(insurerAccount, "accountRef", INSURER_REF);

		// 실제 모의 자금 공급과 별개인 테스트 전용 초기 잔액.
		insurerAccount.credit(250_000L);

		insurerAccountId = accounts.saveAndFlush(insurerAccount).getId();

		firstRecipient = createRecipient("receiver01", "42", "1002123456789", 50_000L);

		secondRecipient = createRecipient("receiver02", "43", "1002987654321", 0L);
	}

	@ParameterizedTest(name = "정리 먼저 실행={0}")
	@ValueSource(booleans = {true, false})
	@DisplayName("지급과 이전 시도 정리는 같은 제어 행 잠금으로 직렬화된다")
	void paymentAndResolutionSerializeOnSameControl(boolean resolutionFirst) throws Exception {
		String request = attemptBody(firstRecipient.grantRef(), 1L);

		// 최초 행 생성 충돌과 분리하여 기존 제어 행의 잠금 순서를 검증한다.
		payoutControls.saveAndFlush(
			ClaimPayoutControl.create(456L, firstRecipient.externalMemberId(), 100_000L, nowUtc()));

		CountDownLatch firstLocked = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);
		CountDownLatch secondEntered = new CountDownLatch(1);

		AtomicInteger invocationCount = new AtomicInteger();

		ClaimPayoutControlService controlSpy = AopTestUtils.getUltimateTargetObject(controlService);

		doAnswer(invocation -> {
			int invocationNumber = invocationCount.incrementAndGet();

			if (invocationNumber == 1) {
				ClaimPayoutControl control = (ClaimPayoutControl)invocation.callRealMethod();

				// 실제 DB 잠금을 획득한 상태에서 첫 번째 요청을 대기시킨다.
				firstLocked.countDown();

				if (!releaseFirst.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("첫 번째 요청의 잠금 해제 신호를 받지 못했습니다.");
				}

				return control;
			}

			if (invocationNumber == 2) {
				// 두 번째 요청은 이 지점 이후 실제 DB 잠금을 기다린다.
				secondEntered.countDown();
			}

			return invocation.callRealMethod();
		}).when(controlSpy).lock(any(ClaimPayoutRequest.class));

		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<MvcResult> first = executor.submit(
				() -> mockMvc.perform(resolutionFirst ? resolve(request) : pay(request)).andReturn());

			assertThat(firstLocked.await(5, TimeUnit.SECONDS)).as("첫 번째 요청이 제어 행 잠금을 획득해야 한다").isTrue();

			Future<MvcResult> second = executor.submit(
				() -> mockMvc.perform(resolutionFirst ? pay(request) : resolve(request)).andReturn());

			assertThat(secondEntered.await(5, TimeUnit.SECONDS)).as("두 번째 요청이 제어 행 잠금 조회에 진입해야 한다").isTrue();

			assertThatThrownBy(() -> second.get(250, TimeUnit.MILLISECONDS)).as(
				"첫 번째 요청이 잠금을 유지하는 동안 두 번째 요청은 완료되지 않아야 한다").isInstanceOf(TimeoutException.class);

			releaseFirst.countDown();

			MvcResult firstResult = first.get(15, TimeUnit.SECONDS);
			MvcResult secondResult = second.get(15, TimeUnit.SECONDS);

			if (resolutionFirst) {
				assertThat(firstResult.getResponse().getStatus()).isEqualTo(200);

				assertThat(readString(firstResult, "$.status")).isEqualTo("RETRY_ALLOWED");

				assertThat(secondResult.getResponse().getStatus()).isEqualTo(409);

				assertState(250_000L, 50_000L, 0L, 0L);

				assertThat(payoutControls.findByPayoutId(456L).orElseThrow().getAttemptNumber()).isEqualTo(2L);
			} else {
				assertThat(firstResult.getResponse().getStatus()).isEqualTo(200);

				assertThat(secondResult.getResponse().getStatus()).isEqualTo(200);

				assertThat(readString(secondResult, "$.status")).isEqualTo("PAID");

				assertThat(readString(secondResult, "$.payment.transactionRef")).isEqualTo(
					readString(firstResult, "$.transactionRef"));

				assertState(150_000L, 150_000L, 0L, 1L);

				assertThat(payoutControls.findByPayoutId(456L).orElseThrow().getAttemptNumber()).isEqualTo(1L);
			}
		} finally {
			// 단언이 실패하더라도 잠금과 실행 스레드를 정리한다.
			releaseFirst.countDown();
			executor.shutdownNow();

			assertThat(executor.awaitTermination(20, TimeUnit.SECONDS)).as("동시 요청 작업이 모두 종료되어야 한다").isTrue();
		}
	}

	@Test
	@DisplayName("보험 서버 토큰으로 보험금·원장·성공 이벤트를 함께 저장한다")
	void paysClaimWithoutSessionOrCsrf() throws Exception {
		MvcResult result = mockMvc.perform(pay(body(456L, firstRecipient, "100000")))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.payoutId").value(456))
			.andExpect(jsonPath("$.insurerAccountRef").value(INSURER_REF))
			.andExpect(jsonPath("$.destinationAccountRef").value(firstRecipient.accountRef()))
			.andExpect(jsonPath("$.amount").value(100000))
			.andExpect(jsonPath("$.currency").value("KRW"))
			.andReturn();

		assertState(150_000L, 150_000L, 0L, 1L);

		BankTransaction transaction = transactions.findAll().getFirst();

		assertThat(transaction.getClientService()).isEqualTo(ClientService.INSURANCE);
		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.CLAIM_PAYOUT);
		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.getBusinessReference()).isEqualTo("claim-payout:456");
		assertThat(transaction.getSourceAccountId()).isEqualTo(insurerAccountId);
		assertThat(transaction.getDestinationAccountId()).isEqualTo(firstRecipient.accountId());
		assertThat(transaction.getDebitGrantId()).isNull();
		assertThat(transaction.getCreditGrantId()).isEqualTo(firstRecipient.grantId());
		assertThat(transaction.getDepositorName()).isEqualTo("테스트 보험사");

		assertThat(readString(result, "$.transactionRef")).isEqualTo(transaction.getTransactionRef());

		List<BankEntry> ledger = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId());

		assertThat(ledger).hasSize(2);
		assertThat(ledger.get(0).getAccountId()).isEqualTo(insurerAccountId);
		assertThat(ledger.get(0).getAmountSigned()).isEqualTo(-100_000L);
		assertThat(ledger.get(1).getAccountId()).isEqualTo(firstRecipient.accountId());
		assertThat(ledger.get(1).getAmountSigned()).isEqualTo(100_000L);

		OffsetDateTime completedAt = OffsetDateTime.parse(readString(result, "$.completedAt"));

		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));

		assertThat(requests.findAll().getFirst().isCompleted()).isTrue();
	}

	@Test
	@DisplayName("동일 지급 건 재요청은 기존 응답과 이벤트를 유지한다")
	void repeatedRequestPaysOnce() throws Exception {
		String request = body(456L, firstRecipient, "100000");

		MvcResult first = mockMvc.perform(pay(request)).andExpect(status().isOk()).andReturn();

		OutboxEvent original = events.findAll().getFirst();
		String eventRef = original.getEventRef();
		String payload = original.getPayload();

		mockMvc.perform(pay(request))
			.andExpect(status().isOk())
			.andExpect(content().json(first.getResponse().getContentAsString()));

		assertState(150_000L, 150_000L, 0L, 1L);

		OutboxEvent replay = events.findAll().getFirst();
		assertThat(replay.getEventRef()).isEqualTo(eventRef);
		assertThat(replay.getPayload()).isEqualTo(payload);
	}

	@Test
	@DisplayName("같은 지급 건에서 금액을 변경하면 409로 거절한다")
	void rejectsChangedAmount() throws Exception {
		mockMvc.perform(pay(body(456L, firstRecipient, "100000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(456L, firstRecipient, "120000")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CLAIM_PAYOUT_CONFLICT"));

		assertState(150_000L, 150_000L, 0L, 1L);
	}

	@Test
	@DisplayName("같은 지급 건의 수령인을 다른 회원으로 변경할 수 없다")
	void rejectsChangedRecipient() throws Exception {
		mockMvc.perform(pay(body(456L, firstRecipient, "100000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(456L, secondRecipient, "100000"))).andExpect(status().isConflict());

		assertState(150_000L, 150_000L, 0L, 1L);
	}

	@Test
	@DisplayName("서로 다른 지급 건은 각각 거래와 이벤트를 저장한다")
	void paysDifferentPayoutIds() throws Exception {
		mockMvc.perform(pay(body(456L, firstRecipient, "100000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(457L, firstRecipient, "100000"))).andExpect(status().isOk());

		assertState(50_000L, 250_000L, 0L, 2L);
	}

	@Test
	@DisplayName("동일한 동시 요청은 한 번만 지급하고 이벤트도 한 건 저장한다")
	void concurrentSameRequestPaysOnce() throws Exception {
		String request = body(456L, firstRecipient, "100000");

		List<MvcResult> results = concurrently(() -> mockMvc.perform(pay(request)).andReturn(),
			() -> mockMvc.perform(pay(request)).andReturn());

		assertStatuses(results, 200, 200);

		assertThat(readString(results.get(0), "$.transactionRef")).isEqualTo(
			readString(results.get(1), "$.transactionRef"));

		assertState(150_000L, 150_000L, 0L, 1L);
	}

	@Test
	@DisplayName("다른 수령인에게 동시에 지급해도 보험사 잔액을 초과하지 않는다")
	void concurrentRecipientsCannotOverdrawInsurer() throws Exception {
		List<MvcResult> results = concurrently(
			() -> mockMvc.perform(pay(body(456L, firstRecipient, "200000"))).andReturn(),
			() -> mockMvc.perform(pay(body(457L, secondRecipient, "200000"))).andReturn());

		assertStatuses(results, 200, 409);

		if (results.get(0).getResponse().getStatus() == 200) {
			assertState(50_000L, 250_000L, 0L, 1L);
		} else {
			assertState(50_000L, 50_000L, 200_000L, 1L);
		}
	}

	@Test
	@DisplayName("원장 저장 실패 시 잔액·거래·멱등성·이벤트를 남기지 않는다")
	void entryFailureRollsBackEverything() throws Exception {
		doThrow(new IllegalStateException("테스트용 원장 저장 실패")).when(entries).saveAllAndFlush(any());

		mockMvc.perform(pay(body(456L, firstRecipient, "100000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("이벤트 저장 실패 시 보험금 지급 전체를 롤백한다")
	void outboxSaveFailureRollsBackEverything() throws Exception {
		doThrow(new IllegalStateException("테스트용 이벤트 저장 실패")).when(events).saveAndFlush(any(OutboxEvent.class));

		mockMvc.perform(pay(body(456L, firstRecipient, "100000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("이벤트 저장 이후 오류가 발생해도 이벤트와 보험금 지급을 함께 롤백한다")
	void failureAfterOutboxInsertRollsBackEverything() throws Exception {

		TransactionOutboxService outboxSpy = AopTestUtils.getUltimateTargetObject(outboxService);

		doAnswer(invocation -> {
			OutboxEvent saved = (OutboxEvent)invocation.callRealMethod();

			assertThat(saved.getId()).isNotNull();

			throw new IllegalStateException("테스트용 이벤트 저장 이후 실패");
		}).when(outboxSpy).recordSucceeded(any(BankTransaction.class));

		mockMvc.perform(pay(body(456L, firstRecipient, "100000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("다른 계좌의 수령 동의를 기록하면 MySQL 외래 키가 거절한다")
	void databaseRejectsCreditGrantForDifferentAccount() {
		BankTransaction invalid = BankTransaction.requestClaimPayout(999L, insurerAccountId, firstRecipient.accountId(),
			secondRecipient.grantId(), 1_000L, "테스트 보험사", nowUtc());

		assertThatThrownBy(() -> transactions.saveAndFlush(invalid)).isInstanceOf(DataIntegrityViolationException.class)
			.hasStackTraceContaining("fk_bank_transaction_credit_grant");

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("서버 토큰이 없으면 401로 거절한다")
	void rejectsMissingToken() throws Exception {
		mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(456L, firstRecipient, "100000")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("잘못된 서버 토큰은 401로 거절한다")
	void rejectsInvalidToken() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer wrong-token")
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(456L, firstRecipient, "100000"))).andExpect(status().isUnauthorized());

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("농업 토큰은 본문 처리 전에 403으로 거절한다")
	void rejectsFarmTokenBeforeReadingBody() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer " + FARM_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content("invalid-json"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("SERVICE_ACCESS_DENIED"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = "PAYOUT_RECEIVE", mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("보험금 수령 목적이 아닌 동의는 사용할 수 없다")
	void rejectsDifferentGrantScope(Scope scope) throws Exception {
		AccountAccessGrant grant = grants.findById(firstRecipient.grantId()).orElseThrow();

		ReflectionTestUtils.setField(grant, "scope", scope);
		grants.saveAndFlush(grant);

		assertUnauthorizedPayout();
	}

	@Test
	@DisplayName("철회된 수령 동의로는 새로운 지급을 실행하지 않는다")
	void rejectsRevokedGrant() throws Exception {
		revokeFirstGrant();

		assertUnauthorizedPayout();
	}

	@Test
	@DisplayName("만료된 수령 동의로는 지급하지 않는다")
	void rejectsExpiredGrant() throws Exception {
		AccountAccessGrant grant = grants.findById(firstRecipient.grantId()).orElseThrow();

		ReflectionTestUtils.setField(grant, "expiresAt", nowUtc().minusSeconds(1));
		grants.saveAndFlush(grant);

		assertUnauthorizedPayout();
	}

	@Test
	@DisplayName("회원 연결이 철회되면 수령 동의가 남아 있어도 지급하지 않는다")
	void rejectsRevokedMemberLink() throws Exception {
		ExternalMemberLink link = links.findById(firstRecipient.linkId()).orElseThrow();

		link.revoke(nowUtc());
		links.saveAndFlush(link);

		assertUnauthorizedPayout();
	}

	@Test
	@DisplayName("동의 철회 후 기존 결과를 재조회해도 지급과 이벤트를 추가하지 않는다")
	void completedPayoutCanReplayAfterGrantRevocation() throws Exception {

		String request = body(456L, firstRecipient, "100000");

		MvcResult first = mockMvc.perform(pay(request)).andExpect(status().isOk()).andReturn();

		revokeFirstGrant();

		mockMvc.perform(pay(request))
			.andExpect(status().isOk())
			.andExpect(content().json(first.getResponse().getContentAsString()));

		mockMvc.perform(pay(body(457L, firstRecipient, "100000"))).andExpect(status().isForbidden());

		assertState(150_000L, 150_000L, 0L, 1L);
	}

	@Test
	@DisplayName("보험사 잔액이 부족하면 지급 기록과 이벤트를 남기지 않는다")
	void rejectsInsufficientInsurerBalance() throws Exception {
		mockMvc.perform(pay(body(456L, firstRecipient, "300000")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CLAIM_PAYOUT_CONFLICT"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("보험사 공용 계좌가 정지 상태면 지급하지 않는다")
	void rejectsInactiveInsurerAccount() throws Exception {
		BankAccount account = accounts.findById(insurerAccountId).orElseThrow();

		ReflectionTestUtils.setField(account, "status", AccountStatus.SUSPENDED);
		accounts.saveAndFlush(account);

		mockMvc.perform(pay(body(456L, firstRecipient, "100000")))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("CLAIM_PAYOUT_UNAVAILABLE"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("사용자 계좌가 정지 상태면 보험사 계좌에서 출금하지 않는다")
	void rejectsInactiveRecipientAccount() throws Exception {
		BankAccount account = accounts.findById(firstRecipient.accountId()).orElseThrow();

		ReflectionTestUtils.setField(account, "status", AccountStatus.SUSPENDED);
		accounts.saveAndFlush(account);

		mockMvc.perform(pay(body(456L, firstRecipient, "100000"))).andExpect(status().isConflict());

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"100000.75", "100000.0", "1e5", "\"100000\"", "null", "0", "-1", "9223372036854775808"})
	@DisplayName("잘못된 지급 금액은 400으로 거절한다")
	void rejectsInvalidAmount(String amountToken) throws Exception {
		mockMvc.perform(pay(body(456L, firstRecipient, amountToken)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	@Test
	@DisplayName("성공한 지급 건에도 소수 금액 요청은 400으로 거절한다")
	void rejectsDecimalAfterSuccess() throws Exception {
		mockMvc.perform(pay(body(456L, firstRecipient, "100000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(456L, firstRecipient, "100000.75"))).andExpect(status().isBadRequest());

		assertState(150_000L, 150_000L, 0L, 1L);
	}

	@Test
	@DisplayName("미지원 Content-Type은 415로 거절한다")
	void rejectsUnsupportedContentType() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.TEXT_PLAIN)
			.content(body(456L, firstRecipient, "100000"))).andExpect(status().isUnsupportedMediaType());

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	private Recipient createRecipient(String loginId, String externalMemberId, String number, long initialBalance) {
		BankCustomer customer = customers.saveAndFlush(
			new BankCustomer(loginId, passwordEncoder.encode("TestPassword123!"), "보험금 수령 고객", "01012345678",
				NationalityType.DOMESTIC, nowUtc().minusDays(1)));

		BankAccount account = BankAccount.openCustomerAccount(customer.getId(), "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));

		if (initialBalance > 0) {
			account.credit(initialBalance);
		}

		account = accounts.saveAndFlush(account);

		ExternalMemberLink link = links.saveAndFlush(
			new ExternalMemberLink(customer.getId(), ServiceCode.INSURANCE, externalMemberId, nowUtc().minusDays(1)));

		AccountAccessGrant grant = grants.saveAndFlush(
			new AccountAccessGrant(link.getId(), customer.getId(), ServiceCode.INSURANCE, account.getId(),
				Scope.PAYOUT_RECEIVE, "v1", nowUtc().minusHours(1), null));

		return new Recipient(externalMemberId, account.getId(), account.getAccountRef(), link.getId(), grant.getId(),
			grant.getGrantRef());
	}

	@Test
	@DisplayName("수령 동의 거절 후 이전 시도를 차단하고 새 동의로 한 번만 지급한다")
	void resolvesRejectedAttemptAndPaysWithNewGrant() throws Exception {
		revokeFirstGrant();

		String original = attemptBody(firstRecipient.grantRef(), 1L);

		mockMvc.perform(pay(original))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CLAIM_PAYOUT_NOT_AUTHORIZED"));

		assertState(250_000L, 50_000L, 0L, 0L);

		AccountAccessGrant replacement = createReplacementGrant();

		mockMvc.perform(resolve(original))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.payoutId").value(456))
			.andExpect(jsonPath("$.attemptNumber").value(1))
			.andExpect(jsonPath("$.status").value("RETRY_ALLOWED"))
			.andExpect(jsonPath("$.nextAttemptNumber").value(2));

		// 정리 요청을 반복해도 번호가 계속 증가하지 않는다.
		mockMvc.perform(resolve(original))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.nextAttemptNumber").value(2));

		// 늦게 도착한 이전 요청은 차단된다.
		mockMvc.perform(pay(original)).andExpect(status().isConflict());

		assertState(250_000L, 50_000L, 0L, 0L);

		String next = attemptBody(replacement.getGrantRef(), 2L);

		MvcResult paid = mockMvc.perform(pay(next)).andExpect(status().isOk()).andReturn();

		String transactionRef = readString(paid, "$.transactionRef");

		mockMvc.perform(pay(next))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactionRef").value(transactionRef));

		assertState(150_000L, 150_000L, 0L, 1L);

		assertThat(payoutControls.findByPayoutId(456L).orElseThrow().getAttemptNumber()).isEqualTo(2L);
	}

	@Test
	@DisplayName("이미 성공한 지급은 동의가 철회돼도 기존 결과를 반환하고 추가 지급하지 않는다")
	void resolvesAlreadySuccessfulPayment() throws Exception {
		String original = attemptBody(firstRecipient.grantRef(), 1L);

		MvcResult paid = mockMvc.perform(pay(original)).andExpect(status().isOk()).andReturn();

		String transactionRef = readString(paid, "$.transactionRef");

		revokeFirstGrant();

		mockMvc.perform(resolve(original))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.payment.payoutId").value(456))
			.andExpect(jsonPath("$.payment.transactionRef").value(transactionRef))
			.andExpect(jsonPath("$.payment.amount").value(100_000));

		mockMvc.perform(resolve(original))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.payment.transactionRef").value(transactionRef));

		assertState(150_000L, 150_000L, 0L, 1L);

		assertThat(payoutControls.findByPayoutId(456L).orElseThrow().getAttemptNumber()).isEqualTo(1L);
	}

	@Test
	@DisplayName("시도를 정리하지 않고 두 번째 번호로 지급하면 거절한다")
	void rejectsUnapprovedNextAttempt() throws Exception {
		String request = attemptBody(firstRecipient.grantRef(), 2L);

		mockMvc.perform(pay(request)).andExpect(status().isConflict());

		assertState(250_000L, 50_000L, 0L, 0L);

		// 거절된 요청이 처음 생성한 제어 행도 함께 롤백되어야 한다.
		assertThat(payoutControls.count()).isZero();
	}

	@Test
	@DisplayName("농업 서버 토큰은 보험금 지급 시도 정리 API를 호출할 수 없다")
	void rejectsFarmServiceResolution() throws Exception {
		mockMvc.perform(post(URL + "/resolve").header("Authorization", "Bearer " + FARM_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(attemptBody(firstRecipient.grantRef(), 1L))).andExpect(status().isForbidden());

		assertState(250_000L, 50_000L, 0L, 0L);
		assertThat(payoutControls.count()).isZero();
	}

	private void assertUnauthorizedPayout() throws Exception {
		mockMvc.perform(pay(body(456L, firstRecipient, "100000")))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CLAIM_PAYOUT_NOT_AUTHORIZED"));

		assertState(250_000L, 50_000L, 0L, 0L);
	}

	private void revokeFirstGrant() {
		AccountAccessGrant grant = grants.findById(firstRecipient.grantId()).orElseThrow();

		grant.revoke(nowUtc());
		grants.saveAndFlush(grant);
	}

	private void assertState(long expectedInsurerBalance, long expectedFirstBalance, long expectedSecondBalance,
		long expectedTransactionCount) {
		long insurerBalance = accounts.findById(insurerAccountId).orElseThrow().getBalance();

		long firstBalance = accounts.findById(firstRecipient.accountId()).orElseThrow().getBalance();

		long secondBalance = accounts.findById(secondRecipient.accountId()).orElseThrow().getBalance();

		assertThat(insurerBalance).isEqualTo(expectedInsurerBalance);
		assertThat(firstBalance).isEqualTo(expectedFirstBalance);
		assertThat(secondBalance).isEqualTo(expectedSecondBalance);

		assertThat(insurerBalance + firstBalance + secondBalance).isEqualTo(300_000L);

		assertThat(transactions.count()).isEqualTo(expectedTransactionCount);
		assertThat(entries.count()).isEqualTo(expectedTransactionCount * 2);
		assertThat(requests.count()).isEqualTo(expectedTransactionCount);
		assertThat(events.count()).isEqualTo(expectedTransactionCount);

		for (BankTransaction transaction : transactions.findAll()) {
			assertEvent(transaction);
		}
	}

	private void assertEvent(BankTransaction transaction) {
		OutboxEvent event = events.findByTransactionIdAndEventType(transaction.getId(),
			OutboxEvent.TRANSACTION_SUCCEEDED).orElseThrow();

		assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
		assertThat(event.getAttemptCount()).isZero();
		assertThat(event.getLockToken()).isNull();
		assertThat(event.getLockedUntil()).isNull();
		assertThat(event.getPublishedAt()).isNull();
		assertThat(event.getOccurredAt()).isEqualTo(transaction.getCompletedAt());
		assertThat(event.getNextAttemptAt()).isEqualTo(transaction.getCompletedAt());

		TransactionSucceededEvent body = objectMapper.readValue(event.getPayload(), TransactionSucceededEvent.class);

		assertThat(body.schemaVersion()).isEqualTo(1);
		assertThat(body.eventRef()).isEqualTo(event.getEventRef());
		assertThat(body.eventType()).isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(body.clientService()).isEqualTo(ClientService.INSURANCE);
		assertThat(body.transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(body.transactionType()).isEqualTo(TransactionType.CLAIM_PAYOUT);
		assertThat(body.businessReference()).isEqualTo(transaction.getBusinessReference());
		assertThat(body.amount()).isEqualTo(transaction.getAmount());
		assertThat(body.currency()).isEqualTo("KRW");
		assertThat(body.status()).isEqualTo(Status.SUCCEEDED);
		assertThat(body.sourceAccountRef()).isEqualTo(INSURER_REF);

		assertThat(body.destinationAccountRef()).isEqualTo(
			accounts.findById(transaction.getDestinationAccountId()).orElseThrow().getAccountRef());

		String occurredAtText = JsonPath.read(event.getPayload(), "$.occurredAt");
		String completedAtText = JsonPath.read(event.getPayload(), "$.completedAt");

		OffsetDateTime occurredAt = OffsetDateTime.parse(occurredAtText);
		OffsetDateTime completedAt = OffsetDateTime.parse(completedAtText);

		assertThat(occurredAt).isEqualTo(completedAt);
		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));
	}

	private MockHttpServletRequestBuilder pay(String request) {
		return post(URL).header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(request);
	}

	private String body(long payoutId, Recipient recipient, String amountToken) {
		return """
			{
			  "payoutId": %d,
			  "externalMemberId": "%s",
			  "grantRef": "%s",
			  "amount": %s
			}
			""".formatted(payoutId, recipient.externalMemberId(), recipient.grantRef(), amountToken);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private String readString(MvcResult result, String path) throws Exception {

		return JsonPath.read(result.getResponse().getContentAsString(), path);
	}

	private List<MvcResult> concurrently(Callable<MvcResult> firstAction, Callable<MvcResult> secondAction) throws
		Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try {
			Future<MvcResult> first = executor.submit(() -> {
				awaitStart(ready, start);
				return firstAction.call();
			});

			Future<MvcResult> second = executor.submit(() -> {
				awaitStart(ready, start);
				return secondAction.call();
			});

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
		} finally {
			start.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	private void awaitStart(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
		ready.countDown();

		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 지급 시작 대기 시간 초과");
		}
	}

	private void assertStatuses(List<MvcResult> results, int firstStatus, int secondStatus) {
		List<Integer> statuses = results.stream().map(result -> result.getResponse().getStatus()).toList();

		assertThat(statuses).containsExactlyInAnyOrder(firstStatus, secondStatus);
	}

	private MockHttpServletRequestBuilder resolve(String request) {
		return post(URL + "/resolve").header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(request);
	}

	private String attemptBody(String grantRef, long attemptNumber) {
		return objectMapper.writeValueAsString(
			Map.of("payoutId", 456L, "externalMemberId", firstRecipient.externalMemberId(), "grantRef", grantRef,
				"amount", 100_000L, "attemptNumber", attemptNumber));
	}

	private AccountAccessGrant createReplacementGrant() {
		AccountAccessGrant previous = grants.findById(firstRecipient.grantId()).orElseThrow();

		return grants.saveAndFlush(
			new AccountAccessGrant(previous.getLinkId(), previous.getCustomerId(), ServiceCode.INSURANCE,
				previous.getAccountId(), Scope.PAYOUT_RECEIVE, "v1", nowUtc(), null));
	}

	private record Recipient(String externalMemberId, Long accountId, String accountRef, Long linkId, Long grantId,
							 String grantRef) {
	}
}