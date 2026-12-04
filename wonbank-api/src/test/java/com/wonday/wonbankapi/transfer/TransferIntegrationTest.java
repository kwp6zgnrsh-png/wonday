package com.wonday.wonbankapi.transfer;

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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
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
@DisplayName("일반 이체 API 통합 테스트")
class TransferIntegrationTest {

	private static final String URL = "/api/transfers";
	private static final String PASSWORD = "TestPassword123!";

	private static final String TRANSFER_REF = "33333333-4444-4555-8666-777777777777";

	private static final String OTHER_TRANSFER_REF = "44444444-5555-4666-8777-888888888888";

	private static final String SOURCE_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String DESTINATION_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String SOURCE_NUMBER = "1002123456789";
	private static final String DESTINATION_NUMBER = "1002987654321";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_transfer_test");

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
		properties.add("wonbank.insurer.operating-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");

		// 이후 추가할 전송 작업자는 이 테스트에서 실행하지 않는다.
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

	private Long sourceId;
	private Long destinationId;

	@BeforeEach
	void setUp() {
		// 현재는 알림 생성 작업자 연결 전이므로 알림 행은 생성되지 않는다.
		// 거래를 참조하는 outbox를 먼저 삭제한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer sender = createCustomer("sender01", "송금 고객");
		BankCustomer recipient = createCustomer("receiver01", "수취 고객");

		sourceId = createAccount(sender.getId(), SOURCE_REF, SOURCE_NUMBER, 5_000L).getId();

		destinationId = createAccount(recipient.getId(), DESTINATION_REF, DESTINATION_NUMBER, 200L).getId();
	}

	@Test
	@DisplayName("이체 성공 시 두 계좌·거래·원장·outbox를 함께 저장한다")
	void transfersSuccessfully() throws Exception {
		AuthState auth = login("sender01");

		MvcResult result = mockMvc.perform(postTransfer(auth, standardBody("1000")))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.transferRef").value(TRANSFER_REF))
			.andExpect(jsonPath("$.sourceAccountRef").value(SOURCE_REF))
			.andExpect(jsonPath("$.destinationBankCode").value("020"))
			.andExpect(jsonPath("$.destinationLastFour").value("4321"))
			.andExpect(jsonPath("$.amount").value(1000))
			.andExpect(jsonPath("$.currency").value("KRW"))
			.andExpect(jsonPath("$.destinationAccountNumber").doesNotExist())
			.andReturn();

		assertState(4_000L, 1_200L, 1L);

		BankTransaction transaction = transactions.findAll().getFirst();

		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.TRANSFER);
		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.getSourceAccountId()).isEqualTo(sourceId);
		assertThat(transaction.getDestinationAccountId()).isEqualTo(destinationId);
		assertThat(transaction.getAmount()).isEqualTo(1_000L);
		assertThat(transaction.getDepositorName()).isEqualTo("송금 고객");

		assertThat(readString(result, "$.transactionRef")).isEqualTo(transaction.getTransactionRef());

		List<BankEntry> ledger = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId());

		assertThat(ledger).hasSize(2);
		assertThat(ledger.get(0).getAccountId()).isEqualTo(sourceId);
		assertThat(ledger.get(0).getAmountSigned()).isEqualTo(-1_000L);
		assertThat(ledger.get(1).getAccountId()).isEqualTo(destinationId);
		assertThat(ledger.get(1).getAmountSigned()).isEqualTo(1_000L);

		assertThat(ledger.get(0).getAmountSigned() + ledger.get(1).getAmountSigned()).isZero();

		OffsetDateTime completedAt = OffsetDateTime.parse(readString(result, "$.completedAt"));

		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));

		assertThat(requests.findAll().getFirst().isCompleted()).isTrue();
	}

	@Test
	@DisplayName("동일 요청 재조회는 추가 이체나 새로운 이벤트를 생성하지 않는다")
	void repeatedRequestTransfersOnce() throws Exception {
		AuthState auth = login("sender01");

		MvcResult first = mockMvc.perform(postTransfer(auth, standardBody("1000")))
			.andExpect(status().isOk())
			.andReturn();

		OutboxEvent originalEvent = events.findAll().getFirst();

		String eventRef = originalEvent.getEventRef();
		String payload = originalEvent.getPayload();

		mockMvc.perform(postTransfer(auth, standardBody("1000")))
			.andExpect(status().isOk())
			.andExpect(content().json(first.getResponse().getContentAsString()));

		assertState(4_000L, 1_200L, 1L);

		OutboxEvent replayEvent = events.findAll().getFirst();

		assertThat(replayEvent.getEventRef()).isEqualTo(eventRef);
		assertThat(replayEvent.getPayload()).isEqualTo(payload);
	}

	@Test
	@DisplayName("같은 참조값으로 이체 금액을 변경하면 409를 반환한다")
	void changedAmountIsConflict() throws Exception {
		AuthState auth = login("sender01");

		mockMvc.perform(postTransfer(auth, standardBody("1000"))).andExpect(status().isOk());

		mockMvc.perform(postTransfer(auth, standardBody("2000")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TRANSFER_CONFLICT"));

		assertState(4_000L, 1_200L, 1L);
	}

	@Test
	@DisplayName("다른 고객은 같은 참조값으로 기존 성공 응답을 조회할 수 없다")
	void anotherCustomerCannotReplay() throws Exception {
		AuthState sender = login("sender01");

		mockMvc.perform(postTransfer(sender, standardBody("1000"))).andExpect(status().isOk());

		AuthState recipient = login("receiver01");

		mockMvc.perform(postTransfer(recipient, standardBody("1000"))).andExpect(status().isConflict());

		assertState(4_000L, 1_200L, 1L);
	}

	@Test
	@DisplayName("동일한 동시 요청은 한 번만 이체하고 이벤트도 한 건만 저장한다")
	void concurrentSameRequestTransfersOnce() throws Exception {
		AuthState auth = login("sender01");

		List<MvcResult> results = concurrently(
			() -> mockMvc.perform(postTransfer(auth, standardBody("1000"))).andReturn(),
			() -> mockMvc.perform(postTransfer(auth, standardBody("1000"))).andReturn());

		assertStatuses(results, 200, 200);

		assertThat(readString(results.get(0), "$.transactionRef")).isEqualTo(
			readString(results.get(1), "$.transactionRef"));

		assertState(4_000L, 1_200L, 1L);
	}

	@Test
	@DisplayName("잔액을 초과하는 동시 출금은 한 건만 성공한다")
	void concurrentWithdrawalsCannotOverdraw() throws Exception {
		AuthState auth = login("sender01");

		String firstBody = standardBody("4000");
		String secondBody = body(OTHER_TRANSFER_REF, SOURCE_REF, DESTINATION_NUMBER, "4000");

		List<MvcResult> results = concurrently(() -> mockMvc.perform(postTransfer(auth, firstBody)).andReturn(),
			() -> mockMvc.perform(postTransfer(auth, secondBody)).andReturn());

		assertStatuses(results, 200, 409);
		assertState(1_000L, 4_200L, 1L);
	}

	@Test
	@DisplayName("반대 방향의 동시 이체도 잔액 합계와 거래별 이벤트를 보존한다")
	void concurrentOppositeTransfersPreserveBalances() throws Exception {
		AuthState sender = login("sender01");
		AuthState recipient = login("receiver01");

		String reverseBody = body(OTHER_TRANSFER_REF, DESTINATION_REF, SOURCE_NUMBER, "100");

		List<MvcResult> results = concurrently(
			() -> mockMvc.perform(postTransfer(sender, standardBody("1000"))).andReturn(),
			() -> mockMvc.perform(postTransfer(recipient, reverseBody)).andReturn());

		assertStatuses(results, 200, 200);
		assertState(4_100L, 1_100L, 2L);
	}

	@Test
	@DisplayName("원장 저장 실패 시 두 계좌·거래·멱등성·이벤트를 남기지 않는다")
	void entryFailureRollsBackEverything() throws Exception {
		AuthState auth = login("sender01");

		doThrow(new IllegalStateException("테스트용 원장 저장 실패")).when(entries).saveAllAndFlush(any());

		mockMvc.perform(postTransfer(auth, standardBody("1000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(5_000L, 200L, 0L);
	}

	@Test
	@DisplayName("outbox 저장 실패 시 잔액·거래·원장·멱등성 기록을 모두 롤백한다")
	void outboxSaveFailureRollsBackEverything() throws Exception {
		AuthState auth = login("sender01");

		doThrow(new IllegalStateException("테스트용 이벤트 저장 실패")).when(events).saveAndFlush(any(OutboxEvent.class));

		mockMvc.perform(postTransfer(auth, standardBody("1000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(5_000L, 200L, 0L);
	}

	@Test
	@DisplayName("outbox가 실제 저장된 뒤 예외가 발생해도 이벤트와 이체를 함께 롤백한다")
	void failureAfterOutboxInsertRollsBackEverything() throws Exception {

		AuthState auth = login("sender01");

		TransactionOutboxService outboxSpy = AopTestUtils.getUltimateTargetObject(outboxService);

		doAnswer(invocation -> {
			OutboxEvent saved = (OutboxEvent)invocation.callRealMethod();

			assertThat(saved.getId()).isNotNull();

			throw new IllegalStateException("테스트용 이벤트 저장 이후 실패");
		}).when(outboxSpy).recordSucceeded(any(BankTransaction.class));

		mockMvc.perform(postTransfer(auth, standardBody("1000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(5_000L, 200L, 0L);
	}

	@Test
	@DisplayName("잔액 부족 요청은 기록을 남기지 않고 같은 참조값으로 재시도할 수 있다")
	void insufficientBalanceDoesNotReserveReference() throws Exception {

		AuthState auth = login("sender01");

		mockMvc.perform(postTransfer(auth, standardBody("6000"))).andExpect(status().isConflict());

		assertState(5_000L, 200L, 0L);

		mockMvc.perform(postTransfer(auth, standardBody("1000"))).andExpect(status().isOk());

		assertState(4_000L, 1_200L, 1L);
	}

	@Test
	@DisplayName("다른 고객 소유의 출금 계좌는 404로 거절한다")
	void rejectsUnownedSourceAccount() throws Exception {
		AuthState auth = login("receiver01");

		mockMvc.perform(postTransfer(auth, standardBody("1000")))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		assertState(5_000L, 200L, 0L);
	}

	@Test
	@DisplayName("같은 계좌로 이체하면 409로 거절한다")
	void rejectsSameAccount() throws Exception {
		AuthState auth = login("sender01");

		String request = body(TRANSFER_REF, SOURCE_REF, SOURCE_NUMBER, "1000");

		mockMvc.perform(postTransfer(auth, request)).andExpect(status().isConflict());

		assertState(5_000L, 200L, 0L);
	}

	@Test
	@DisplayName("타행 은행 코드는 400으로 거절한다")
	void rejectsOtherBank() throws Exception {
		AuthState auth = login("sender01");

		String request = standardBody("1000").replace("\"020\"", "\"004\"");

		mockMvc.perform(postTransfer(auth, request))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertState(5_000L, 200L, 0L);
	}

	@Test
	@DisplayName("비로그인 요청은 CSRF 토큰이 없어도 401로 거절한다")
	void rejectsAnonymousRequest() throws Exception {
		mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(standardBody("1000")))
			.andExpect(status().isUnauthorized());

		assertState(5_000L, 200L, 0L);
	}

	@Test
	@DisplayName("로그인했어도 CSRF 토큰이 없으면 403으로 거절한다")
	void rejectsMissingCsrf() throws Exception {
		AuthState auth = login("sender01");

		mockMvc.perform(
				post(URL).session(auth.session()).contentType(MediaType.APPLICATION_JSON).content(standardBody("1000")))
			.andExpect(status().isForbidden());

		assertState(5_000L, 200L, 0L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"1000.75", "1000.0", "1e3", "\"1000\"", "null", "0", "-1", "9223372036854775808"})
	@DisplayName("잘못된 금액은 400으로 거절하고 잔액과 기록을 변경하지 않는다")
	void rejectsInvalidAmount(String amountToken) throws Exception {
		AuthState auth = login("sender01");

		mockMvc.perform(postTransfer(auth, standardBody(amountToken)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertState(5_000L, 200L, 0L);
	}

	@Test
	@DisplayName("성공한 이체 참조값에 소수 금액을 보내도 400으로 거절한다")
	void rejectsDecimalAfterSuccess() throws Exception {
		AuthState auth = login("sender01");

		mockMvc.perform(postTransfer(auth, standardBody("1000"))).andExpect(status().isOk());

		mockMvc.perform(postTransfer(auth, standardBody("1000.75"))).andExpect(status().isBadRequest());

		assertState(4_000L, 1_200L, 1L);
	}

	@Test
	@DisplayName("지원하지 않는 Content-Type은 415로 거절한다")
	void rejectsUnsupportedContentType() throws Exception {
		AuthState auth = login("sender01");

		mockMvc.perform(post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.TEXT_PLAIN)
			.content(standardBody("1000"))).andExpect(status().isUnsupportedMediaType());

		assertState(5_000L, 200L, 0L);
	}

	private BankCustomer createCustomer(String loginId, String name) {
		return customers.saveAndFlush(
			new BankCustomer(loginId, passwordEncoder.encode(PASSWORD), name, "01012345678", NationalityType.DOMESTIC,
				TestFixtures.nowUtc()));
	}

	private BankAccount createAccount(Long customerId, String accountRef, String number, long initialBalance) {
		BankAccount account = BankAccount.openCustomerAccount(customerId, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), TestFixtures.nowUtc());

		ReflectionTestUtils.setField(account, "accountRef", accountRef);

		// 테스트 전용 초기 잔액이다.
		account.credit(initialBalance);

		return accounts.saveAndFlush(account);
	}

	private void assertState(long expectedSourceBalance, long expectedDestinationBalance,
		long expectedTransactionCount) {
		BankAccount source = accounts.findById(sourceId).orElseThrow();

		BankAccount destination = accounts.findById(destinationId).orElseThrow();

		assertThat(source.getBalance()).isEqualTo(expectedSourceBalance);
		assertThat(destination.getBalance()).isEqualTo(expectedDestinationBalance);

		assertThat(source.getBalance() + destination.getBalance()).isEqualTo(5_200L);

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
		assertThat(body.clientService()).isEqualTo(ClientService.WONBANK);
		assertThat(body.transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(body.transactionType()).isEqualTo(TransactionType.TRANSFER);
		assertThat(body.businessReference()).isEqualTo(transaction.getBusinessReference());
		assertThat(body.amount()).isEqualTo(transaction.getAmount());
		assertThat(body.currency()).isEqualTo("KRW");
		assertThat(body.status()).isEqualTo(Status.SUCCEEDED);

		assertThat(body.sourceAccountRef()).isEqualTo(
			accounts.findById(transaction.getSourceAccountId()).orElseThrow().getAccountRef());

		assertThat(body.destinationAccountRef()).isEqualTo(
			accounts.findById(transaction.getDestinationAccountId()).orElseThrow().getAccountRef());

		String occurredAtText = JsonPath.read(event.getPayload(), "$.occurredAt");

		String completedAtText = JsonPath.read(event.getPayload(), "$.completedAt");

		OffsetDateTime occurredAt = OffsetDateTime.parse(occurredAtText);
		OffsetDateTime completedAt = OffsetDateTime.parse(completedAtText);

		assertThat(occurredAt).isEqualTo(completedAt);

		assertThat(occurredAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));
		assertThat(event.getPayload()).doesNotContain(SOURCE_NUMBER, DESTINATION_NUMBER);
	}

	private String standardBody(String amountToken) {
		return body(TRANSFER_REF, SOURCE_REF, DESTINATION_NUMBER, amountToken);
	}

	private String body(String transferRef, String sourceAccountRef, String destinationNumber, String amountToken) {
		return """
			{
			  "transferRef": "%s",
			  "sourceAccountRef": "%s",
			  "destinationBankCode": "020",
			  "destinationAccountNumber": "%s",
			  "amount": %s
			}
			""".formatted(transferRef, sourceAccountRef, destinationNumber, amountToken);
	}

	private MockHttpServletRequestBuilder postTransfer(AuthState auth, String request) {
		return post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(request);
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
			throw new IllegalStateException("동시 이체 시작 대기 시간 초과");
		}
	}

	private void assertStatuses(List<MvcResult> results, int firstStatus, int secondStatus) {
		List<Integer> statuses = results.stream().map(result -> result.getResponse().getStatus()).toList();

		assertThat(statuses).containsExactlyInAnyOrder(firstStatus, secondStatus);
	}

	private record AuthState(MockHttpSession session, String headerName, String token) {
		@Override
		public String toString() {
			return "AuthState[REDACTED]";
		}
	}
}