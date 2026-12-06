package com.wonday.wonbankapi.insurance;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.insurer.config.InsurerAccountSettings;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.payout.repository.ClaimPayoutControlRepository;
import com.wonday.wonbankapi.premium.repository.PremiumPaymentControlRepository;
import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

// 재조회는 현재 공용 계좌 설정을 읽지 않아야 한다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Tag("integration")
@DisplayName("보험 거래의 공용 계좌 설정 변경 후 재조회 통합 테스트")
class InsuranceTransactionReplayIntegrationTest {

	private static final String INSURANCE_TOKEN = "insurance-replay-test-token";

	private static final String ACCOUNT_A_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String ACCOUNT_B_REF = "dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb";

	private static final String GRANT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	// 현재 구현을 호출하지 않고 독립 계산한 기존 v1 지문.
	private static final String PREMIUM_V1 = "ac796a4880cca6b24e1da82fac26d6665b199fafdbd48cddd3e6ce2a928c2229";

	private static final String PAYOUT_V1 = "624048551b67f2a7ee57d803cf5dcaad5579d621ce2dcdd7ac24a047f553413c";

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_insurance_replay_test");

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

		properties.add("wonbank.insurer.operating-account-ref", () -> ACCOUNT_A_REF);
		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);
		properties.add("wonbank.member-link.farm-service-token", () -> "farm-replay-test-token");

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
	private BankEntryRepository entries;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private Clock clock;

	@Autowired
	private OutboxEventRepository events;

	@Autowired
	private PremiumPaymentControlRepository controls;

	@Autowired
	private ClaimPayoutControlRepository payoutControls;

	@MockitoSpyBean
	private InsurerAccountSettings insurerSettings;

	private Long customerId;
	private Long customerAccountId;
	private Long accountAId;
	private Long accountBId;
	private Long linkId;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 MySQL 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		payoutControls.deleteAll();
		controls.deleteAll();
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		LocalDateTime createdAt = nowUtc().minusDays(1);

		BankCustomer customer = customers.saveAndFlush(
			new BankCustomer("replay-user", passwordEncoder.encode("TestPassword123!"), "보험 거래 고객", "01012345678",
				NationalityType.DOMESTIC, createdAt));

		customerId = customer.getId();

		BankAccount customerAccount = BankAccount.openCustomerAccount(customerId, "020",
			crypto.encrypt("020", "1002123456789"), crypto.fingerprint("020", "1002123456789"), "6789", createdAt);

		// 격리된 테스트 DB에서만 사용하는 초기 잔액.
		customerAccount.credit(30_000L);
		customerAccountId = accounts.saveAndFlush(customerAccount).getId();

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("replay-ins", passwordEncoder.encode("TestPassword123!"), "테스트 보험사",
				"0212345678", createdAt));

		accountAId = createOperatingAccount(insurer, "1005123456789", ACCOUNT_A_REF, 250_000L);

		accountBId = createOperatingAccount(insurer, "1005987654321", ACCOUNT_B_REF, 70_000L);

		ExternalMemberLink link = links.saveAndFlush(
			new ExternalMemberLink(customerId, ServiceCode.INSURANCE, "42", createdAt));

		linkId = link.getId();
	}

	@ParameterizedTest(name = "{0} / 설정 제거={1} / 기존 v1 기록={2}")
	@MethodSource("replayCases")
	@DisplayName("설정 변경 후에도 원래 성공 응답을 반환하고 변경된 금액은 거절한다")
	void replaysCompletedTransactionAfterConfigurationChange(PaymentKind kind, boolean missingConfiguration,
		boolean legacyRecord) throws Exception {
		createGrant(kind);

		MvcResult first = perform(kind, body(kind, false, amount(kind)));

		assertThat(first.getResponse().getStatus()).isEqualTo(200);
		assertInitialPaymentState(kind);

		BankTransaction transaction = transactions.findAll().getFirst();

		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);

		String originalTransactionRef = transaction.getTransactionRef();

		assertThat(
			objectMapper.readTree(first.getResponse().getContentAsString()).path("transactionRef").asText()).isEqualTo(
			originalTransactionRef);

		assertThat(objectMapper.readTree(first.getResponse().getContentAsString())
			.path("insurerAccountRef")
			.asText()).isEqualTo(ACCOUNT_A_REF);

		if (legacyRecord) {
			replaceWithLegacyFingerprint(kind);
		}

		IdempotencyRequest storedRequest = requests.findAll().getFirst();

		String originalFingerprint = storedRequest.getRequestFingerprint();

		DatabaseState beforeReplay = databaseState();

		changeConfiguration(missingConfiguration);
		clearInvocations(insurerSettings);

		MvcResult replay = perform(kind, body(kind, false, amount(kind)));

		assertThat(replay.getResponse().getStatus()).isEqualTo(200);

		assertThat(objectMapper.readTree(replay.getResponse().getContentAsString())).isEqualTo(
			objectMapper.readTree(first.getResponse().getContentAsString()));

		assertThat(databaseState()).isEqualTo(beforeReplay);

		assertThat(transactions.findAll().getFirst().getTransactionRef()).isEqualTo(originalTransactionRef);

		assertThat(requests.findAll().getFirst().getRequestFingerprint()).isEqualTo(originalFingerprint);

		// 再조회는 현재 공용 계좌 설정을 읽지 않아야 한다.
		verifyNoInteractions(insurerSettings);

		MvcResult changed = perform(kind, body(kind, false, amount(kind) + 1_000L));

		assertThat(changed.getResponse().getStatus()).isEqualTo(409);
		assertThat(databaseState()).isEqualTo(beforeReplay);

		verifyNoInteractions(insurerSettings);
	}

	@ParameterizedTest(name = "{0} / 설정 제거={1}")
	@MethodSource("configurationCases")
	@DisplayName("새로운 업무 건은 변경된 공용 계좌 설정을 확인한다")
	void newTransactionUsesCurrentConfiguration(PaymentKind kind, boolean missingConfiguration) throws Exception {
		createGrant(kind);

		MvcResult first = perform(kind, body(kind, false, amount(kind)));

		assertThat(first.getResponse().getStatus()).isEqualTo(200);
		assertInitialPaymentState(kind);

		DatabaseState beforeNewRequest = databaseState();

		changeConfiguration(missingConfiguration);
		clearInvocations(insurerSettings);

		MvcResult next = perform(kind, body(kind, true, 1_000L));

		verify(insurerSettings, atLeastOnce()).requireOperatingAccountRef();

		if (missingConfiguration) {
			assertThat(next.getResponse().getStatus()).isEqualTo(503);
			assertThat(databaseState()).isEqualTo(beforeNewRequest);
			return;
		}

		assertThat(next.getResponse().getStatus()).isEqualTo(200);

		assertThat(objectMapper.readTree(next.getResponse().getContentAsString())
			.path("insurerAccountRef")
			.asText()).isEqualTo(ACCOUNT_B_REF);

		long customerChange = kind == PaymentKind.PREMIUM ? -1_000L : 1_000L;

		long insurerChange = -customerChange;

		DatabaseState expected = new DatabaseState(beforeNewRequest.customerBalance() + customerChange,
			beforeNewRequest.accountABalance(), beforeNewRequest.accountBBalance() + insurerChange, 2L, 4L, 2L);

		assertThat(databaseState()).isEqualTo(expected);
	}

	private Long createOperatingAccount(BankCustomer insurer, String number, String accountRef, long initialBalance) {
		BankAccount account = BankAccount.openInsurerOperatingAccount(insurer, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));

		ReflectionTestUtils.setField(account, "accountRef", accountRef);

		account.credit(initialBalance);

		return accounts.saveAndFlush(account).getId();
	}

	private void createGrant(PaymentKind kind) {
		Scope scope = kind == PaymentKind.PREMIUM ? Scope.PREMIUM_PAYMENT : Scope.PAYOUT_RECEIVE;

		AccountAccessGrant grant = new AccountAccessGrant(linkId, customerId, ServiceCode.INSURANCE, customerAccountId,
			scope, "v1", nowUtc().minusHours(1), null);

		ReflectionTestUtils.setField(grant, "grantRef", GRANT_REF);

		grants.saveAndFlush(grant);
	}

	private void replaceWithLegacyFingerprint(PaymentKind kind) {
		IdempotencyRequest request = requests.findAll().getFirst();

		String fingerprint = kind == PaymentKind.PREMIUM ? PREMIUM_V1 : PAYOUT_V1;

		// 실제 이체와 성공 응답은 유지하고,
		// 과거 버전으로 저장된 지문만 재현한다.
		ReflectionTestUtils.setField(request, "requestFingerprint", fingerprint);

		requests.saveAndFlush(request);
	}

	private void changeConfiguration(boolean missingConfiguration) {
		if (missingConfiguration) {
			doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "보험사 공용 계좌가 설정되지 않았습니다.")).when(
				insurerSettings).requireOperatingAccountRef();
		} else {
			doReturn(ACCOUNT_B_REF).when(insurerSettings).requireOperatingAccountRef();
		}
	}

	private void assertInitialPaymentState(PaymentKind kind) {
		DatabaseState expected =
			kind == PaymentKind.PREMIUM ? new DatabaseState(20_000L, 260_000L, 70_000L, 1L, 2L, 1L) :
				new DatabaseState(130_000L, 150_000L, 70_000L, 1L, 2L, 1L);

		assertThat(databaseState()).isEqualTo(expected);
	}

	private DatabaseState databaseState() {
		assertThat(events.count()).as("성공 거래마다 outbox 이벤트가 한 건씩 존재해야 한다").isEqualTo(transactions.count());

		return new DatabaseState(accounts.findById(customerAccountId).orElseThrow().getBalance(),
			accounts.findById(accountAId).orElseThrow().getBalance(),
			accounts.findById(accountBId).orElseThrow().getBalance(), transactions.count(), entries.count(),
			requests.count());
	}

	private MvcResult perform(PaymentKind kind, String body) throws Exception {

		String url = kind == PaymentKind.PREMIUM ? "/api/internal/premium-payments" : "/api/internal/claim-payouts";

		return mockMvc.perform(post(url).header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andReturn();
	}

	private String body(PaymentKind kind, boolean nextBusiness, long amount) {
		if (kind == PaymentKind.PREMIUM) {
			long installmentNumber = nextBusiness ? 2L : 1L;

			return """
				{
				  "contractId": 123,
				  "installmentNumber": %d,
				  "externalMemberId": "42",
				  "grantRef": "%s",
				  "amount": %d
				}
				""".formatted(installmentNumber, GRANT_REF, amount);
		}

		long payoutId = nextBusiness ? 457L : 456L;

		return """
			{
			  "payoutId": %d,
			  "externalMemberId": "42",
			  "grantRef": "%s",
			  "amount": %d
			}
			""".formatted(payoutId, GRANT_REF, amount);
	}

	private long amount(PaymentKind kind) {
		return kind == PaymentKind.PREMIUM ? 10_000L : 100_000L;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private static Stream<Arguments> replayCases() {
		return Stream.of(PaymentKind.values())
			.flatMap(kind -> Stream.of(Arguments.of(kind, false, false), Arguments.of(kind, true, false),
				Arguments.of(kind, false, true), Arguments.of(kind, true, true)));
	}

	private static Stream<Arguments> configurationCases() {
		return Stream.of(PaymentKind.values())
			.flatMap(kind -> Stream.of(Arguments.of(kind, false), Arguments.of(kind, true)));
	}

	private enum PaymentKind {
		PREMIUM, PAYOUT
	}

	private record DatabaseState(long customerBalance, long accountABalance, long accountBBalance,
								 long transactionCount, long entryCount, long requestCount) {
	}
}