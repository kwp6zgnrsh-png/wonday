package com.wonday.wonbankapi.funding;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.outbox.dto.TransactionSucceededEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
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
@Testcontainers
@DisplayName("관리자 모의 자금 공급 API 통합 테스트")
class SimulationFundingIntegrationTest {

	private static final String URL = "/api/admin/simulation-fundings";

	private static final String ADMIN_LOGIN = "admin01";
	private static final String USER_LOGIN = "user01";
	private static final String PASSWORD = "TestPassword123!";

	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String OPERATING_ACCOUNT_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String CUSTOMER_ACCOUNT_REF = "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa";

	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";

	private static final String OTHER_FUNDING_REF = "22222222-3333-4444-8555-666666666666";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_simulation_funding_test");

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

		// 충전은 인증 출금 계좌 설정 없이도 가능해야 한다.
		properties.add("wonbank.one-won.source-account-ref", () -> "");
		properties.add("wonbank.insurer.operating-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");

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
	private BankTransactionRepository transactions;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@MockitoSpyBean
	private BankEntryRepository entries;

	@MockitoSpyBean
	private OutboxEventRepository events;

	@MockitoSpyBean
	private TransactionOutboxService outboxService;

	private Long administratorId;
	private Long accountId;
	private Long operatingAccountId;
	private Long customerAccountId;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer administrator = customer(ADMIN_LOGIN);

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);

		administratorId = customers.saveAndFlush(administrator).getId();

		BankCustomer user = customers.saveAndFlush(customer(USER_LOGIN));

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("insurer01", passwordEncoder.encode(PASSWORD), "테스트 보험사", "0212345678",
				TestFixtures.nowUtc()));

		String verificationNumber = "1005123456789";

		BankAccount verification = BankAccount.openInsurerVerificationAccount(insurer, "020",
			crypto.encrypt("020", verificationNumber), crypto.fingerprint("020", verificationNumber), "6789",
			TestFixtures.nowUtc());

		ReflectionTestUtils.setField(verification, "accountRef", ACCOUNT_REF);

		accountId = accounts.saveAndFlush(verification).getId();

		String operatingNumber = "1005987654321";

		BankAccount operating = BankAccount.openInsurerOperatingAccount(insurer, "020",
			crypto.encrypt("020", operatingNumber), crypto.fingerprint("020", operatingNumber), "4321",
			TestFixtures.nowUtc());

		ReflectionTestUtils.setField(operating, "accountRef", OPERATING_ACCOUNT_REF);

		operatingAccountId = accounts.saveAndFlush(operating).getId();

		String customerNumber = "1002123456789";

		BankAccount personal = BankAccount.openCustomerAccount(user.getId(), "020",
			crypto.encrypt("020", customerNumber), crypto.fingerprint("020", customerNumber), "6789",
			TestFixtures.nowUtc());

		ReflectionTestUtils.setField(personal, "accountRef", CUSTOMER_ACCOUNT_REF);

		customerAccountId = accounts.saveAndFlush(personal).getId();
	}

	@Test
	@DisplayName("관리자가 충전하면 잔액·성공 거래·입금 원장·outbox를 함께 저장한다")
	void fundsAccount() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		MvcResult result = mockMvc.perform(fund(auth, FUNDING_REF, 10_000L))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.fundingRef").value(FUNDING_REF))
			.andExpect(jsonPath("$.accountRef").value(ACCOUNT_REF))
			.andExpect(jsonPath("$.amount").value(10000))
			.andExpect(jsonPath("$.currency").value("KRW"))
			.andReturn();

		assertState(10_000L, 1L);

		BankTransaction transaction = transactions.findAll().getFirst();

		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.MOCK_FUNDING);
		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.getSourceAccountId()).isNull();
		assertThat(transaction.getDestinationAccountId()).isEqualTo(accountId);
		assertThat(transaction.getAmount()).isEqualTo(10_000L);

		assertThat(readString(result, "$.transactionRef")).isEqualTo(transaction.getTransactionRef());

		List<BankEntry> ledger = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId());

		assertThat(ledger).hasSize(1);

		BankEntry credit = ledger.getFirst();

		assertThat(credit.getEntryNo()).isEqualTo(2);
		assertThat(credit.getAccountId()).isEqualTo(accountId);
		assertThat(credit.getAmountSigned()).isEqualTo(10_000L);
		assertThat(credit.getCurrency()).isEqualTo("KRW");
		assertThat(credit.getRecordedAt()).isEqualTo(transaction.getCompletedAt());

		OffsetDateTime completedAt = OffsetDateTime.parse(readString(result, "$.completedAt"));

		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));

		assertThat(requests.findAll().getFirst().isCompleted()).isTrue();
	}

	@ParameterizedTest
	@EnumSource(value = AccountType.class, names = {"CUSTOMER", "INSURER_VERIFICATION", "INSURER_OPERATING"})
	@DisplayName("개인·인증 전용·보험사 공용 계좌 중 요청한 계좌만 충전하고 이벤트를 저장한다")
	void fundsRequestedAccount(AccountType type) throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		String targetRef = switch (type) {
			case CUSTOMER -> CUSTOMER_ACCOUNT_REF;
			case INSURER_VERIFICATION -> ACCOUNT_REF;
			case INSURER_OPERATING -> OPERATING_ACCOUNT_REF;
			default -> throw new IllegalArgumentException(type.name());
		};

		Long targetId = switch (type) {
			case CUSTOMER -> customerAccountId;
			case INSURER_VERIFICATION -> accountId;
			case INSURER_OPERATING -> operatingAccountId;
			default -> throw new IllegalArgumentException(type.name());
		};

		mockMvc.perform(authorizedPost(auth, body(FUNDING_REF, targetRef, 10_000L)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accountRef").value(targetRef))
			.andExpect(jsonPath("$.amount").value(10000));

		assertBalances(type == AccountType.INSURER_VERIFICATION ? 10_000L : 0L,
			type == AccountType.INSURER_OPERATING ? 10_000L : 0L, type == AccountType.CUSTOMER ? 10_000L : 0L, 1L);

		BankTransaction transaction = transactions.findAll().getFirst();

		assertThat(transaction.getDestinationAccountId()).isEqualTo(targetId);

		BankEntry entry = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId()).getFirst();

		assertThat(entry.getAccountId()).isEqualTo(targetId);
		assertThat(entry.getAmountSigned()).isEqualTo(10_000L);
	}

	@Test
	@DisplayName("같은 공급 요청은 기존 응답과 이벤트를 유지하고 추가 충전하지 않는다")
	void repeatedRequestDoesNotCreditAgain() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		MvcResult first = mockMvc.perform(fund(auth, FUNDING_REF, 10_000L)).andExpect(status().isOk()).andReturn();

		OutboxEvent original = events.findAll().getFirst();
		String originalRef = original.getEventRef();
		String originalPayload = original.getPayload();

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L))
			.andExpect(status().isOk())
			.andExpect(content().json(first.getResponse().getContentAsString()));

		assertState(10_000L, 1L);

		OutboxEvent replayed = events.findAll().getFirst();

		assertThat(replayed.getEventRef()).isEqualTo(originalRef);
		assertThat(replayed.getPayload()).isEqualTo(originalPayload);
	}

	@Test
	@DisplayName("같은 공급 참조값으로 금액을 변경하면 409를 반환하고 이벤트를 추가하지 않는다")
	void changedAmountIsConflict() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L)).andExpect(status().isOk());

		mockMvc.perform(fund(auth, FUNDING_REF, 20_000L))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MOCK_FUNDING_CONFLICT"));

		assertState(10_000L, 1L);
	}

	@Test
	@DisplayName("같은 공급 참조값으로 대상 계좌를 바꾸면 409를 반환한다")
	void changedAccountIsConflict() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L)).andExpect(status().isOk());

		mockMvc.perform(authorizedPost(auth, body(FUNDING_REF, CUSTOMER_ACCOUNT_REF, 10_000L)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MOCK_FUNDING_CONFLICT"));

		assertState(10_000L, 1L);
	}

	@Test
	@DisplayName("동일한 동시 요청은 한 번만 충전하고 거래와 이벤트를 한 건씩 저장한다")
	void concurrentSameRequestCreditsOnce() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		List<MvcResult> results = concurrently(() -> mockMvc.perform(fund(auth, FUNDING_REF, 10_000L)).andReturn(),
			() -> mockMvc.perform(fund(auth, FUNDING_REF, 10_000L)).andReturn());

		for (MvcResult result : results) {
			assertThat(result.getResponse().getStatus()).isEqualTo(200);
		}

		assertThat(readString(results.get(0), "$.transactionRef")).isEqualTo(
			readString(results.get(1), "$.transactionRef"));

		assertState(10_000L, 1L);
	}

	@Test
	@DisplayName("서로 다른 동시 공급 건은 두 금액과 거래별 이벤트를 모두 반영한다")
	void concurrentDifferentRequestsPreserveBothCredits() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		List<MvcResult> results = concurrently(() -> mockMvc.perform(fund(auth, FUNDING_REF, 10_000L)).andReturn(),
			() -> mockMvc.perform(fund(auth, OTHER_FUNDING_REF, 20_000L)).andReturn());

		for (MvcResult result : results) {
			assertThat(result.getResponse().getStatus()).isEqualTo(200);
		}

		assertThat(readString(results.get(0), "$.transactionRef")).isNotEqualTo(
			readString(results.get(1), "$.transactionRef"));

		assertState(30_000L, 2L);

		assertThat(events.findAll()).extracting(OutboxEvent::getEventRef).doesNotHaveDuplicates();
	}

	@Test
	@DisplayName("원장 저장 실패 시 잔액·거래·멱등성 기록·outbox를 모두 롤백한다")
	void entryFailureRollsBackEverything() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		doThrow(new IllegalStateException("테스트용 원장 저장 실패")).when(entries).saveAndFlush(any(BankEntry.class));

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(0L, 0L);
	}

	@Test
	@DisplayName("outbox 저장 실패 시 잔액·거래·원장·멱등성 기록을 모두 롤백한다")
	void outboxFailureRollsBackEverything() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		doThrow(new IllegalStateException("테스트용 outbox 저장 실패")).when(events).saveAndFlush(any(OutboxEvent.class));

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(0L, 0L);
	}

	@Test
	@DisplayName("outbox 저장 후 실패해도 전체 롤백하고 같은 요청으로 다시 충전할 수 있다")
	void failureAfterOutboxInsertAllowsRetry() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		TransactionOutboxService outboxSpy = AopTestUtils.getUltimateTargetObject(outboxService);

		doAnswer(invocation -> {
			OutboxEvent saved = (OutboxEvent)invocation.callRealMethod();

			assertThat(saved.getId()).isNotNull();

			throw new IllegalStateException("테스트용 outbox 저장 후 실패");
		}).when(outboxSpy).recordSucceeded(any(BankTransaction.class));

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(0L, 0L);

		// 실패 주입만 해제하고 같은 업무 참조값으로 재요청한다.
		doCallRealMethod().when(outboxSpy).recordSucceeded(any(BankTransaction.class));

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fundingRef").value(FUNDING_REF));

		assertState(10_000L, 1L);
	}

	@Test
	@DisplayName("비로그인 요청은 CSRF 토큰이 없어도 401로 거절한다")
	void anonymousIsUnauthorized() throws Exception {
		mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(FUNDING_REF, 10_000L)))
			.andExpect(status().isUnauthorized());

		assertState(0L, 0L);
	}

	@Test
	@DisplayName("일반 고객의 로그인 세션으로는 충전할 수 없다")
	void normalCustomerIsForbidden() throws Exception {
		AuthState auth = login(USER_LOGIN);

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L)).andExpect(status().isForbidden());

		assertState(0L, 0L);
	}

	@Test
	@DisplayName("관리자도 CSRF 토큰이 없으면 충전할 수 없다")
	void administratorWithoutCsrfIsForbidden() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(post(URL).session(auth.session())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(FUNDING_REF, 10_000L))).andExpect(status().isForbidden());

		assertState(0L, 0L);
	}

	@Test
	@DisplayName("관리자의 CSRF 토큰이 잘못되어도 충전할 수 없다")
	void administratorWithInvalidCsrfIsForbidden() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(post(URL).session(auth.session())
			.header(auth.headerName(), "invalid-token")
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(FUNDING_REF, 10_000L))).andExpect(status().isForbidden());

		assertState(0L, 0L);
	}

	@Test
	@DisplayName("관리자 권한 해제 후에는 기존 성공 요청의 재조회도 거절한다")
	void revokedAdministratorCannotReplay() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L)).andExpect(status().isOk());

		BankCustomer administrator = customers.findById(administratorId).orElseThrow();

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.CUSTOMER);

		customers.saveAndFlush(administrator);

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		assertState(10_000L, 1L);
	}

	@ParameterizedTest
	@MethodSource("invalidRequests")
	@DisplayName("잘못된 참조값·대상 계좌·금액은 400으로 거절하고 이벤트를 생성하지 않는다")
	void invalidRequestDoesNotWrite(String request) throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(authorizedPost(auth, request))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertState(0L, 0L);
	}

	@Test
	@DisplayName("잔액 한도를 초과하는 충전은 거래·멱등성 기록·이벤트를 남기지 않는다")
	void balanceOverflowDoesNotWrite() throws Exception {
		BankAccount account = accounts.findById(accountId).orElseThrow();

		long initialBalance = Long.MAX_VALUE - 9_999L;

		// 한도 검증을 위한 전용 테스트 데이터다.
		account.credit(initialBalance);
		accounts.saveAndFlush(account);

		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(fund(auth, FUNDING_REF, 10_000L))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MOCK_FUNDING_CONFLICT"));

		assertState(initialBalance, 0L);
	}

	private BankCustomer customer(String loginId) {
		return new BankCustomer(loginId, passwordEncoder.encode(PASSWORD), "충전 테스트 고객", "01012345678",
			NationalityType.DOMESTIC, TestFixtures.nowUtc());
	}

	private void assertState(long expectedBalance, long expectedCount) {
		assertBalances(expectedBalance, 0L, 0L, expectedCount);
	}

	private void assertBalances(long verificationBalance, long operatingBalance, long personalBalance,
		long expectedCount) {
		assertThat(accounts.findById(accountId).orElseThrow().getBalance()).isEqualTo(verificationBalance);

		assertThat(accounts.findById(operatingAccountId).orElseThrow().getBalance()).isEqualTo(operatingBalance);

		assertThat(accounts.findById(customerAccountId).orElseThrow().getBalance()).isEqualTo(personalBalance);

		assertThat(transactions.count()).isEqualTo(expectedCount);
		assertThat(entries.count()).isEqualTo(expectedCount);
		assertThat(requests.count()).isEqualTo(expectedCount);
		assertThat(events.count()).isEqualTo(expectedCount);

		for (BankTransaction transaction : transactions.findAll()) {
			assertEvent(transaction);
		}
	}

	private void assertEvent(BankTransaction transaction) {
		OutboxEvent event = events.findByTransactionIdAndEventType(transaction.getId(),
			OutboxEvent.TRANSACTION_SUCCEEDED).orElseThrow();

		assertThat(event.getEventRef()).isNotBlank();
		assertThat(event.getTransactionId()).isEqualTo(transaction.getId());
		assertThat(event.getEventType()).isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
		assertThat(event.getAttemptCount()).isZero();
		assertThat(event.getLockToken()).isNull();
		assertThat(event.getLockedUntil()).isNull();
		assertThat(event.getLastErrorCode()).isNull();
		assertThat(event.getPublishedAt()).isNull();
		assertThat(event.getOccurredAt()).isEqualTo(transaction.getCompletedAt());
		assertThat(event.getNextAttemptAt()).isEqualTo(transaction.getCompletedAt());

		TransactionSucceededEvent payload = objectMapper.readValue(event.getPayload(), TransactionSucceededEvent.class);

		String destinationRef = accounts.findById(transaction.getDestinationAccountId()).orElseThrow().getAccountRef();

		assertThat(payload.schemaVersion()).isEqualTo(1);
		assertThat(payload.eventRef()).isEqualTo(event.getEventRef());
		assertThat(payload.eventType()).isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(payload.clientService()).isEqualTo(ClientService.WONBANK);
		assertThat(payload.transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(payload.transactionType()).isEqualTo(TransactionType.MOCK_FUNDING);
		assertThat(payload.businessReference()).isEqualTo(transaction.getBusinessReference());
		assertThat(payload.sourceAccountRef()).isNull();
		assertThat(payload.destinationAccountRef()).isEqualTo(destinationRef);
		assertThat(payload.amount()).isEqualTo(transaction.getAmount());
		assertThat(payload.currency()).isEqualTo("KRW");
		assertThat(payload.status()).isEqualTo(Status.SUCCEEDED);

		// DTO 변환 시 시간대 보정의 영향을 피하고 저장된 JSON을 직접 검증한다.
		String occurredAtText = JsonPath.read(event.getPayload(), "$.occurredAt");

		String completedAtText = JsonPath.read(event.getPayload(), "$.completedAt");

		OffsetDateTime occurredAt = OffsetDateTime.parse(occurredAtText);
		OffsetDateTime completedAt = OffsetDateTime.parse(completedAtText);

		assertThat(occurredAt).isEqualTo(completedAt);
		assertThat(occurredAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));
	}

	private MockHttpServletRequestBuilder fund(AuthState auth, String fundingRef, long amount) {
		return authorizedPost(auth, body(fundingRef, amount));
	}

	private MockHttpServletRequestBuilder authorizedPost(AuthState auth, String request) {
		return post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(request);
	}

	private static String body(String fundingRef, long amount) {
		return body(fundingRef, ACCOUNT_REF, amount);
	}

	private static String body(String fundingRef, String accountRef, long amount) {
		return """
			{
			  "fundingRef": "%s",
			  "accountRef": "%s",
			  "amount": %d
			}
			""".formatted(fundingRef, accountRef, amount);
	}

	private static Stream<String> invalidRequests() {
		return Stream.of("{}", """
				{
				  "fundingRef": "11111111-2222-4333-8444-555555555555",
				  "amount": 10000
				}
				""", body("invalid", ACCOUNT_REF, 10_000L), body(FUNDING_REF, "invalid", 10_000L),
			body(FUNDING_REF, ACCOUNT_REF, 0L), body(FUNDING_REF, ACCOUNT_REF, -1L));
	}

	private AuthState login(String loginId) throws Exception {
		AuthState beforeLogin = csrf(null);

		MvcResult result = mockMvc.perform(post("/api/auth/login").session(beforeLogin.session())
			.header(beforeLogin.headerName(), beforeLogin.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "loginId": "%s",
				  "password": "%s"
				}
				""".formatted(loginId, PASSWORD))).andExpect(status().isNoContent()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		mockMvc.perform(get("/api/auth/me").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.loginId").value(loginId));

		return csrf(session);
	}

	private AuthState csrf(MockHttpSession session) throws Exception {
		MockHttpServletRequestBuilder request = get("/api/auth/csrf");

		if (session != null) {
			request.session(session);
		}

		MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();

		return new AuthState(Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false)),
			readString(result, "$.headerName"), readString(result, "$.token"));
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
			throw new IllegalStateException("동시 요청 시작 대기 시간 초과");
		}
	}

	private record AuthState(MockHttpSession session, String headerName, String token) {
		@Override
		public String toString() {
			return "AuthState[REDACTED]";
		}
	}
}