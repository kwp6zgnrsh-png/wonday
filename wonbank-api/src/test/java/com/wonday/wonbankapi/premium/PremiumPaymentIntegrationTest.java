package com.wonday.wonbankapi.premium;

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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import com.wonday.wonbankapi.premium.repository.PremiumPaymentControlRepository;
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
@DisplayName("보험 서버 보험료 수납 API 통합 테스트")
class PremiumPaymentIntegrationTest {

	private static final String URL = "/api/internal/premium-payments";

	private static final String INSURANCE_TOKEN = "premium-insurance-test-token";
	private static final String FARM_TOKEN = "premium-farm-test-token";

	private static final String INSURER_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_premium_payment_test");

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
	private PremiumPaymentControlRepository controls;

	@MockitoSpyBean
	private BankEntryRepository entries;

	@MockitoSpyBean
	private OutboxEventRepository events;

	@MockitoSpyBean
	private TransactionOutboxService outboxService;

	private Long sourceId;
	private Long insurerAccountId;
	private Long linkId;
	private Long grantId;
	private String grantRef;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		controls.deleteAll();
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		LocalDateTime now = nowUtc();

		BankCustomer customer = customers.saveAndFlush(
			new BankCustomer("premium01", passwordEncoder.encode("TestPassword123!"), "보험료 납부 고객", "01012345678",
				NationalityType.DOMESTIC, now.minusDays(1)));

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("insurer01", passwordEncoder.encode("TestPassword123!"), "테스트 보험사",
				"0212345678", now.minusDays(1)));

		String sourceNumber = "1002123456789";

		BankAccount source = BankAccount.openCustomerAccount(customer.getId(), "020",
			crypto.encrypt("020", sourceNumber), crypto.fingerprint("020", sourceNumber), "6789", now.minusDays(1));

		// 실제 자금 공급 정책과 별개인 테스트 전용 초기 잔액.
		source.credit(30_000L);
		source = accounts.saveAndFlush(source);
		sourceId = source.getId();

		String insurerNumber = "1005123456789";

		BankAccount insurerAccount = BankAccount.openInsurerOperatingAccount(insurer, "020",
			crypto.encrypt("020", insurerNumber), crypto.fingerprint("020", insurerNumber), "6789", now.minusDays(1));

		ReflectionTestUtils.setField(insurerAccount, "accountRef", INSURER_REF);
		insurerAccount.credit(500L);

		insurerAccountId = accounts.saveAndFlush(insurerAccount).getId();

		ExternalMemberLink link = links.saveAndFlush(
			new ExternalMemberLink(customer.getId(), ServiceCode.INSURANCE, "42", now.minusDays(1)));
		linkId = link.getId();

		AccountAccessGrant grant = grants.saveAndFlush(
			new AccountAccessGrant(link.getId(), customer.getId(), ServiceCode.INSURANCE, source.getId(),
				Scope.PREMIUM_PAYMENT, "v1", now.minusHours(1), null));

		grantId = grant.getId();
		grantRef = grant.getGrantRef();
	}

	@Test
	@DisplayName("보험 서버 토큰으로 보험료·원장·성공 이벤트를 함께 저장한다")
	void collectsPremiumWithoutSessionOrCsrf() throws Exception {
		MvcResult result = mockMvc.perform(pay(body(1L, "10000")))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.contractId").value(123))
			.andExpect(jsonPath("$.installmentNumber").value(1))
			.andExpect(jsonPath("$.amount").value(10000))
			.andExpect(jsonPath("$.currency").value("KRW"))
			.andExpect(jsonPath("$.insurerAccountRef").value(INSURER_REF))
			.andReturn();

		assertState(20_000L, 10_500L, 1L);

		BankTransaction transaction = transactions.findAll().getFirst();

		assertThat(transaction.getClientService()).isEqualTo(ClientService.INSURANCE);
		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.PREMIUM);
		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.getBusinessReference()).isEqualTo("premium:123:1");
		assertThat(transaction.getDebitGrantId()).isEqualTo(grantId);
		assertThat(transaction.getSourceAccountId()).isEqualTo(sourceId);
		assertThat(transaction.getDestinationAccountId()).isEqualTo(insurerAccountId);
		assertThat(transaction.getDepositorName()).isEqualTo("보험료 납부 고객");

		assertThat(readString(result, "$.transactionRef")).isEqualTo(transaction.getTransactionRef());

		List<BankEntry> ledger = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId());

		assertThat(ledger).hasSize(2);
		assertThat(ledger.get(0).getAccountId()).isEqualTo(sourceId);
		assertThat(ledger.get(0).getAmountSigned()).isEqualTo(-10_000L);
		assertThat(ledger.get(1).getAccountId()).isEqualTo(insurerAccountId);
		assertThat(ledger.get(1).getAmountSigned()).isEqualTo(10_000L);

		OffsetDateTime completedAt = OffsetDateTime.parse(readString(result, "$.completedAt"));

		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));

		assertThat(requests.findAll().getFirst().isCompleted()).isTrue();
	}

	@Test
	@DisplayName("같은 계약·회차의 재요청은 기존 결과와 이벤트를 유지한다")
	void repeatedRequestCollectsOnce() throws Exception {
		MvcResult first = mockMvc.perform(pay(body(1L, "10000"))).andExpect(status().isOk()).andReturn();

		OutboxEvent original = events.findAll().getFirst();
		String eventRef = original.getEventRef();
		String payload = original.getPayload();

		mockMvc.perform(pay(body(1L, "10000")))
			.andExpect(status().isOk())
			.andExpect(content().json(first.getResponse().getContentAsString()));

		assertState(20_000L, 10_500L, 1L);

		OutboxEvent replay = events.findAll().getFirst();
		assertThat(replay.getEventRef()).isEqualTo(eventRef);
		assertThat(replay.getPayload()).isEqualTo(payload);
	}

	@Test
	@DisplayName("같은 계약과 회차에서 금액을 변경하면 409로 거절한다")
	void changedAmountIsConflict() throws Exception {
		mockMvc.perform(pay(body(1L, "10000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(1L, "12000")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PREMIUM_PAYMENT_CONFLICT"));

		assertState(20_000L, 10_500L, 1L);
	}

	@Test
	@DisplayName("다음 납부 회차는 별도의 거래와 이벤트로 저장한다")
	void collectsDifferentInstallments() throws Exception {
		mockMvc.perform(pay(body(1L, "10000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(2L, "10000"))).andExpect(status().isOk());

		assertState(10_000L, 20_500L, 2L);
	}

	@Test
	@DisplayName("동일한 동시 요청은 한 번만 출금하고 이벤트도 한 건 저장한다")
	void concurrentSameRequestCollectsOnce() throws Exception {
		List<MvcResult> results = concurrently(() -> mockMvc.perform(pay(body(1L, "10000"))).andReturn(),
			() -> mockMvc.perform(pay(body(1L, "10000"))).andReturn());

		assertStatuses(results, 200, 200);

		assertThat(readString(results.get(0), "$.transactionRef")).isEqualTo(
			readString(results.get(1), "$.transactionRef"));

		assertState(20_000L, 10_500L, 1L);
	}

	@Test
	@DisplayName("서로 다른 회차의 동시 출금도 계좌 잔액을 초과할 수 없다")
	void concurrentInstallmentsCannotOverdraw() throws Exception {
		List<MvcResult> results = concurrently(() -> mockMvc.perform(pay(body(1L, "20000"))).andReturn(),
			() -> mockMvc.perform(pay(body(2L, "20000"))).andReturn());

		assertStatuses(results, 200, 409);
		assertState(10_000L, 20_500L, 1L);
	}

	@Test
	@DisplayName("원장 저장 실패 시 잔액·거래·멱등성·이벤트를 남기지 않는다")
	void entryFailureRollsBackEverything() throws Exception {
		doThrow(new IllegalStateException("테스트용 원장 저장 실패")).when(entries).saveAllAndFlush(any());

		mockMvc.perform(pay(body(1L, "10000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(30_000L, 500L, 0L);
	}

	@Test
	@DisplayName("이벤트 저장 실패 시 보험료 수납 전체를 롤백한다")
	void outboxSaveFailureRollsBackEverything() throws Exception {
		doThrow(new IllegalStateException("테스트용 이벤트 저장 실패")).when(events).saveAndFlush(any(OutboxEvent.class));

		mockMvc.perform(pay(body(1L, "10000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(30_000L, 500L, 0L);
	}

	@Test
	@DisplayName("이벤트 저장 이후 오류가 발생해도 이벤트와 수납을 함께 롤백한다")
	void failureAfterOutboxInsertRollsBackEverything() throws Exception {

		TransactionOutboxService outboxSpy = AopTestUtils.getUltimateTargetObject(outboxService);

		doAnswer(invocation -> {
			OutboxEvent saved = (OutboxEvent)invocation.callRealMethod();

			assertThat(saved.getId()).isNotNull();

			throw new IllegalStateException("테스트용 이벤트 저장 이후 실패");
		}).when(outboxSpy).recordSucceeded(any(BankTransaction.class));

		mockMvc.perform(pay(body(1L, "10000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(30_000L, 500L, 0L);
	}

	@Test
	@DisplayName("서버 토큰이 없으면 401을 반환한다")
	void rejectsMissingToken() throws Exception {
		mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(1L, "10000")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		assertState(30_000L, 500L, 0L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"Bearer wrong-token", "Basic invalid", "Bearer "})
	@DisplayName("유효하지 않은 서버 인증은 401로 거절한다")
	void rejectsInvalidToken(String authorization) throws Exception {
		mockMvc.perform(post(URL).header("Authorization", authorization)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(1L, "10000"))).andExpect(status().isUnauthorized());

		assertState(30_000L, 500L, 0L);
	}

	@Test
	@DisplayName("농업 토큰은 잘못된 본문도 역직렬화 전에 403으로 거절한다")
	void rejectsFarmTokenBeforeReadingBody() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer " + FARM_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content("invalid-json"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("SERVICE_ACCESS_DENIED"));

		assertState(30_000L, 500L, 0L);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = "PREMIUM_PAYMENT", mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("다른 목적의 동의로는 보험료를 출금할 수 없다")
	void rejectsDifferentGrantScope(Scope scope) throws Exception {
		AccountAccessGrant grant = grants.findById(grantId).orElseThrow();

		ReflectionTestUtils.setField(grant, "scope", scope);
		grants.saveAndFlush(grant);

		assertUnauthorizedPayment();
	}

	@Test
	@DisplayName("철회된 출금 동의로는 새로운 수납을 실행하지 않는다")
	void rejectsRevokedGrant() throws Exception {
		revokeGrant();

		assertUnauthorizedPayment();
	}

	@Test
	@DisplayName("만료된 출금 동의로는 수납하지 않는다")
	void rejectsExpiredGrant() throws Exception {
		AccountAccessGrant grant = grants.findById(grantId).orElseThrow();

		ReflectionTestUtils.setField(grant, "expiresAt", nowUtc().minusSeconds(1));
		grants.saveAndFlush(grant);

		assertUnauthorizedPayment();
	}

	@Test
	@DisplayName("회원 연결이 철회되면 출금 동의가 남아 있어도 거절한다")
	void rejectsRevokedMemberLink() throws Exception {
		ExternalMemberLink link = links.findById(linkId).orElseThrow();

		link.revoke(nowUtc());
		links.saveAndFlush(link);

		assertUnauthorizedPayment();
	}

	@Test
	@DisplayName("성공 후 동의를 철회해도 기존 결과와 이벤트는 유지한다")
	void completedPaymentCanReplayAfterGrantRevocation() throws Exception {

		MvcResult first = mockMvc.perform(pay(body(1L, "10000"))).andExpect(status().isOk()).andReturn();

		revokeGrant();

		mockMvc.perform(pay(body(1L, "10000")))
			.andExpect(status().isOk())
			.andExpect(content().json(first.getResponse().getContentAsString()));

		assertState(20_000L, 10_500L, 1L);

		mockMvc.perform(pay(body(2L, "10000"))).andExpect(status().isForbidden());

		assertState(20_000L, 10_500L, 1L);
	}

	@Test
	@DisplayName("보험사 공용 계좌가 정지 상태면 출금하지 않는다")
	void rejectsInactiveInsurerAccount() throws Exception {
		BankAccount account = accounts.findById(insurerAccountId).orElseThrow();

		ReflectionTestUtils.setField(account, "status", AccountStatus.SUSPENDED);
		accounts.saveAndFlush(account);

		mockMvc.perform(pay(body(1L, "10000")))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("PREMIUM_PAYMENT_UNAVAILABLE"));

		assertState(30_000L, 500L, 0L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"10000.75", "10000.0", "1e4", "\"10000\"", "null", "0", "-1", "9223372036854775808"})
	@DisplayName("잘못된 금액은 서비스 실행 전에 400으로 거절한다")
	void rejectsInvalidAmount(String amountToken) throws Exception {
		mockMvc.perform(pay(body(1L, amountToken)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertState(30_000L, 500L, 0L);
	}

	@Test
	@DisplayName("성공한 계약과 회차에도 소수 금액 요청은 400으로 거절한다")
	void rejectsDecimalAfterSuccess() throws Exception {
		mockMvc.perform(pay(body(1L, "10000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(1L, "10000.75"))).andExpect(status().isBadRequest());

		assertState(20_000L, 10_500L, 1L);
	}

	@Test
	@DisplayName("미지원 Content-Type은 415로 거절한다")
	void rejectsUnsupportedContentType() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.TEXT_PLAIN)
			.content(body(1L, "10000"))).andExpect(status().isUnsupportedMediaType());

		assertState(30_000L, 500L, 0L);
	}

	private void assertUnauthorizedPayment() throws Exception {
		mockMvc.perform(pay(body(1L, "10000")))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("PREMIUM_PAYMENT_NOT_AUTHORIZED"));

		assertState(30_000L, 500L, 0L);
	}

	private void revokeGrant() {
		AccountAccessGrant grant = grants.findById(grantId).orElseThrow();

		grant.revoke(nowUtc());
		grants.saveAndFlush(grant);
	}

	private void assertState(long expectedSourceBalance, long expectedInsurerBalance, long expectedTransactionCount) {
		BankAccount source = accounts.findById(sourceId).orElseThrow();
		BankAccount insurer = accounts.findById(insurerAccountId).orElseThrow();

		assertThat(source.getBalance()).isEqualTo(expectedSourceBalance);
		assertThat(insurer.getBalance()).isEqualTo(expectedInsurerBalance);
		assertThat(source.getBalance() + insurer.getBalance()).isEqualTo(30_500L);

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
		assertThat(body.transactionType()).isEqualTo(TransactionType.PREMIUM);
		assertThat(body.businessReference()).isEqualTo(transaction.getBusinessReference());
		assertThat(body.amount()).isEqualTo(transaction.getAmount());
		assertThat(body.currency()).isEqualTo("KRW");
		assertThat(body.status()).isEqualTo(Status.SUCCEEDED);
		assertThat(body.destinationAccountRef()).isEqualTo(INSURER_REF);

		assertThat(body.sourceAccountRef()).isEqualTo(accounts.findById(sourceId).orElseThrow().getAccountRef());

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

	private String body(long installmentNumber, String amountToken) {
		return """
			{
			  "contractId": 123,
			  "installmentNumber": %d,
			  "externalMemberId": "42",
			  "grantRef": "%s",
			  "amount": %s
			}
			""".formatted(installmentNumber, grantRef, amountToken);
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
			throw new IllegalStateException("동시 수납 시작 대기 시간 초과");
		}
	}

	private void assertStatuses(List<MvcResult> results, int firstStatus, int secondStatus) {
		List<Integer> statuses = results.stream().map(result -> result.getResponse().getStatus()).toList();

		assertThat(statuses).containsExactlyInAnyOrder(firstStatus, secondStatus);
	}
}