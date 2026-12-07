package com.wonday.wonbankapi.transaction;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.insurer.config.InsurerAccountSettings;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.payout.repository.ClaimPayoutControlRepository;
import com.wonday.wonbankapi.premium.repository.PremiumPaymentControlRepository;
import com.wonday.wonbankapi.salary.repository.SalaryPaymentControlRepository;
import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Tag("integration")
@DisplayName("서버 금융거래 결과 조회 API 통합 테스트")
class InternalTransactionQueryIntegrationTest {

	private static final String PREFIX = "/api/internal/transactions";

	private static final String INSURANCE_TOKEN = "query-insurance-test-token";

	private static final String FARM_TOKEN = "query-farm-test-token";

	private static final String INSURER_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_transaction_query_test");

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
	private BankEntryRepository entries;

	@Autowired
	private IdempotencyRequestRepository requests;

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

	@Autowired
	private SalaryPaymentControlRepository salaryControls;

	@MockitoSpyBean
	private InsurerAccountSettings insurerSettings;

	private Long payerAccountId;
	private Long workerAccountId;
	private Long insurerAccountId;

	private String payerAccountRef;
	private String workerAccountRef;

	private String premiumGrantRef;
	private String payoutGrantRef;
	private String employerGrantRef;
	private String workerGrantRef;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		salaryControls.deleteAll();
		payoutControls.deleteAll();
		controls.deleteAll();
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer payer = createIndividual("query-user");
		BankCustomer worker = createIndividual("query-worker");

		BankAccount payerAccount = createPersonalAccount(payer, "1002123456789", 100_000L);

		payerAccountId = payerAccount.getId();
		payerAccountRef = payerAccount.getAccountRef();

		BankAccount workerAccount = createPersonalAccount(worker, "1002987654321", 0L);

		workerAccountId = workerAccount.getId();
		workerAccountRef = workerAccount.getAccountRef();

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("query-ins", "test-password-hash", "조회 테스트 보험사", "0212345678",
				nowUtc().minusDays(1)));

		String insurerNumber = "1005123456789";

		BankAccount insurerAccount = BankAccount.openInsurerOperatingAccount(insurer, "020",
			crypto.encrypt("020", insurerNumber), crypto.fingerprint("020", insurerNumber), "6789",
			nowUtc().minusDays(1));

		ReflectionTestUtils.setField(insurerAccount, "accountRef", INSURER_REF);

		// 실제 자금 공급 정책과 별개인 격리된 테스트 초기 잔액.
		insurerAccount.credit(500_000L);

		insurerAccountId = accounts.saveAndFlush(insurerAccount).getId();

		ExternalMemberLink insuranceLink = createLink(payer.getId(), ServiceCode.INSURANCE, "42");

		ExternalMemberLink employerLink = createLink(payer.getId(), ServiceCode.FARM, "101");

		ExternalMemberLink workerLink = createLink(worker.getId(), ServiceCode.FARM, "42");

		premiumGrantRef = createGrant(insuranceLink, payerAccountId, Scope.PREMIUM_PAYMENT);

		payoutGrantRef = createGrant(insuranceLink, payerAccountId, Scope.PAYOUT_RECEIVE);

		employerGrantRef = createGrant(employerLink, payerAccountId, Scope.SALARY_PAYMENT);

		workerGrantRef = createGrant(workerLink, workerAccountId, Scope.SALARY_RECEIVE);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("거래 생성 전에는 404이며 지급 완료 후 같은 업무 ID로 결과를 조회한다")
	void queriesCompletedTransactionWithoutChangingState(TransactionType type) throws Exception {
		DatabaseState initial = databaseState();

		mockMvc.perform(query(type))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));

		assertThat(databaseState()).isEqualTo(initial);

		MvcResult payment = pay(type);

		assertPaidState(type);

		BankTransaction transaction = transactions.findAll().getFirst();

		DatabaseState beforeQuery = databaseState();

		String sourceRef = type == TransactionType.CLAIM_PAYOUT ? INSURER_REF : payerAccountRef;

		String destinationRef = switch (type) {
			case PREMIUM -> INSURER_REF;
			case CLAIM_PAYOUT -> payerAccountRef;
			case SALARY -> workerAccountRef;
			default -> throw new IllegalArgumentException(type.name());
		};

		MvcResult first = mockMvc.perform(query(type))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.transactionRef").value(readString(payment, "$.transactionRef")))
			.andExpect(jsonPath("$.transactionType").value(type.name()))
			.andExpect(jsonPath("$.businessReference").value(transaction.getBusinessReference()))
			.andExpect(jsonPath("$.sourceAccountRef").value(sourceRef))
			.andExpect(jsonPath("$.destinationAccountRef").value(destinationRef))
			.andExpect(jsonPath("$.amount").value(10000))
			.andExpect(jsonPath("$.currency").value("KRW"))
			.andExpect(jsonPath("$.status").value("SUCCEEDED"))
			.andReturn();

		OffsetDateTime requestedAt = OffsetDateTime.parse(readString(first, "$.requestedAt"));

		OffsetDateTime completedAt = OffsetDateTime.parse(readString(first, "$.completedAt"));

		assertThat(requestedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(requestedAt.toInstant()).isEqualTo(transaction.getRequestedAt().toInstant(ZoneOffset.UTC));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));

		assertThat(first.getRequest().getSession(false)).isNull();

		MvcResult replay = mockMvc.perform(query(type)).andExpect(status().isOk()).andReturn();

		assertThat(objectMapper.readTree(replay.getResponse().getContentAsString())).isEqualTo(
			objectMapper.readTree(first.getResponse().getContentAsString()));

		assertThat(databaseState()).isEqualTo(beforeQuery);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("연결과 동의를 철회한 뒤에도 완료된 거래 결과는 조회할 수 있다")
	void queriesHistoryAfterLinkAndGrantRevocation(TransactionType type) throws Exception {
		MvcResult payment = pay(type);

		List<AccountAccessGrant> allGrants = grants.findAll();

		for (AccountAccessGrant grant : allGrants) {
			grant.revoke(nowUtc());
		}
		grants.saveAllAndFlush(allGrants);

		List<ExternalMemberLink> allLinks = links.findAll();

		for (ExternalMemberLink link : allLinks) {
			link.revoke(nowUtc());
		}
		links.saveAllAndFlush(allLinks);

		DatabaseState beforeQuery = databaseState();

		mockMvc.perform(query(type))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactionRef").value(readString(payment, "$.transactionRef")));

		assertThat(databaseState()).isEqualTo(beforeQuery);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT"})
	@DisplayName("공용 계좌 설정이 제거되어도 기존 보험 거래는 조회할 수 있다")
	void queriesInsuranceHistoryWithoutCurrentConfiguration(TransactionType type) throws Exception {
		MvcResult payment = pay(type);
		DatabaseState beforeQuery = databaseState();

		doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "보험사 공용 계좌가 설정되지 않았습니다.")).when(
			insurerSettings).requireOperatingAccountRef();

		clearInvocations(insurerSettings);

		mockMvc.perform(query(type))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactionRef").value(readString(payment, "$.transactionRef")));

		verifyNoInteractions(insurerSettings);
		assertThat(databaseState()).isEqualTo(beforeQuery);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("다른 서버 토큰으로 기존 거래를 조회하면 403으로 거절한다")
	void rejectsWrongServiceToken(TransactionType type) throws Exception {

		pay(type);
		DatabaseState beforeQuery = databaseState();

		String wrongToken = type == TransactionType.SALARY ? INSURANCE_TOKEN : FARM_TOKEN;

		mockMvc.perform(get(queryUrl(type)).header("Authorization", "Bearer " + wrongToken))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("SERVICE_ACCESS_DENIED"));

		assertThat(databaseState()).isEqualTo(beforeQuery);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("토큰이 없으면 세션과 CSRF 없이 401을 반환한다")
	void rejectsMissingToken(TransactionType type) throws Exception {
		DatabaseState initial = databaseState();

		mockMvc.perform(get(queryUrl(type)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		assertThat(databaseState()).isEqualTo(initial);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("잘못된 서버 토큰은 401로 거절한다")
	void rejectsInvalidToken(TransactionType type) throws Exception {
		DatabaseState initial = databaseState();

		mockMvc.perform(get(queryUrl(type)).header("Authorization", "Bearer wrong-token"))
			.andExpect(status().isUnauthorized());

		assertThat(databaseState()).isEqualTo(initial);
	}

	@ParameterizedTest
	@MethodSource("invalidQueries")
	@DisplayName("누락·문자열·범위 초과·0 이하의 업무 ID는 400으로 거절한다")
	void rejectsInvalidQuery(String url, String token) throws Exception {

		DatabaseState initial = databaseState();

		mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertThat(databaseState()).isEqualTo(initial);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("조회 경로에 POST를 보내면 403으로 거절한다")
	void rejectsUnsupportedMethod(TransactionType type) throws Exception {

		DatabaseState initial = databaseState();

		mockMvc.perform(post(queryUrl(type)).header("Authorization", "Bearer " + token(type)))
			.andExpect(status().isForbidden());

		assertThat(databaseState()).isEqualTo(initial);
	}

	private BankCustomer createIndividual(String loginId) {
		return customers.saveAndFlush(
			new BankCustomer(loginId, "test-password-hash", "조회 테스트 고객", "01012345678", NationalityType.DOMESTIC,
				nowUtc().minusDays(1)));
	}

	private BankAccount createPersonalAccount(BankCustomer customer, String number, long initialBalance) {
		BankAccount account = BankAccount.openCustomerAccount(customer.getId(), "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));

		if (initialBalance > 0) {
			account.credit(initialBalance);
		}

		return accounts.saveAndFlush(account);
	}

	private ExternalMemberLink createLink(Long customerId, ServiceCode serviceCode, String externalMemberId) {
		return links.saveAndFlush(
			new ExternalMemberLink(customerId, serviceCode, externalMemberId, nowUtc().minusDays(1)));
	}

	private String createGrant(ExternalMemberLink link, Long accountId, Scope scope) {
		return grants.saveAndFlush(
			new AccountAccessGrant(link.getId(), link.getCustomerId(), link.getServiceCode(), accountId, scope, "v1",
				nowUtc().minusHours(1), null)).getGrantRef();
	}

	private MvcResult pay(TransactionType type) throws Exception {
		String url = switch (type) {
			case PREMIUM -> "/api/internal/premium-payments";
			case CLAIM_PAYOUT -> "/api/internal/claim-payouts";
			case SALARY -> "/api/internal/salary-payments";
			default -> throw new IllegalArgumentException(type.name());
		};

		String body = switch (type) {
			case PREMIUM -> """
				{
				  "contractId": 123,
				  "installmentNumber": 1,
				  "externalMemberId": "42",
				  "grantRef": "%s",
				  "amount": 10000
				}
				""".formatted(premiumGrantRef);

			case CLAIM_PAYOUT -> """
				{
				  "payoutId": 456,
				  "externalMemberId": "42",
				  "grantRef": "%s",
				  "amount": 10000
				}
				""".formatted(payoutGrantRef);

			case SALARY -> """
				{
				  "workAssignmentId": 789,
				  "employerExternalMemberId": "101",
				  "workerExternalMemberId": "42",
				  "employerGrantRef": "%s",
				  "workerGrantRef": "%s",
				  "amount": 10000
				}
				""".formatted(employerGrantRef, workerGrantRef);

			default -> throw new IllegalArgumentException(type.name());
		};

		return mockMvc.perform(post(url).header("Authorization", "Bearer " + token(type))
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isOk()).andReturn();
	}

	private MockHttpServletRequestBuilder query(TransactionType type) {
		return get(queryUrl(type)).header("Authorization", "Bearer " + token(type));
	}

	private String queryUrl(TransactionType type) {
		return switch (type) {
			case PREMIUM -> PREFIX + "/premium-payments" + "?contractId=123&installmentNumber=1";

			case CLAIM_PAYOUT -> PREFIX + "/claim-payouts/456";

			case SALARY -> PREFIX + "/salary-payments/789";

			default -> throw new IllegalArgumentException(type.name());
		};
	}

	private String token(TransactionType type) {
		return type == TransactionType.SALARY ? FARM_TOKEN : INSURANCE_TOKEN;
	}

	private void assertPaidState(TransactionType type) {
		DatabaseState expected = switch (type) {
			case PREMIUM -> new DatabaseState(90_000L, 0L, 510_000L, 1L, 2L, 1L);

			case CLAIM_PAYOUT -> new DatabaseState(110_000L, 0L, 490_000L, 1L, 2L, 1L);

			case SALARY -> new DatabaseState(90_000L, 10_000L, 500_000L, 1L, 2L, 1L);

			default -> throw new IllegalArgumentException(type.name());
		};

		assertThat(databaseState()).isEqualTo(expected);
	}

	private DatabaseState databaseState() {
		assertThat(events.count()).as("성공 거래마다 outbox 이벤트가 한 건씩 존재해야 한다").isEqualTo(transactions.count());

		return new DatabaseState(accounts.findById(payerAccountId).orElseThrow().getBalance(),
			accounts.findById(workerAccountId).orElseThrow().getBalance(),
			accounts.findById(insurerAccountId).orElseThrow().getBalance(), transactions.count(), entries.count(),
			requests.count());
	}

	private String readString(MvcResult result, String path) throws Exception {

		return JsonPath.read(result.getResponse().getContentAsString(), path);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private static Stream<Arguments> invalidQueries() {
		String premium = PREFIX + "/premium-payments";
		String payout = PREFIX + "/claim-payouts/";
		String salary = PREFIX + "/salary-payments/";

		return Stream.of(Arguments.of(premium, INSURANCE_TOKEN),
			Arguments.of(premium + "?contractId=123", INSURANCE_TOKEN),
			Arguments.of(premium + "?installmentNumber=1", INSURANCE_TOKEN),
			Arguments.of(premium + "?contractId=0&installmentNumber=1", INSURANCE_TOKEN),
			Arguments.of(premium + "?contractId=123&installmentNumber=-1", INSURANCE_TOKEN),
			Arguments.of(premium + "?contractId=abc&installmentNumber=1", INSURANCE_TOKEN),
			Arguments.of(premium + "?contractId=9223372036854775808" + "&installmentNumber=1", INSURANCE_TOKEN),
			Arguments.of(payout + "0", INSURANCE_TOKEN), Arguments.of(payout + "-1", INSURANCE_TOKEN),
			Arguments.of(payout + "abc", INSURANCE_TOKEN),
			Arguments.of(payout + "9223372036854775808", INSURANCE_TOKEN), Arguments.of(salary + "0", FARM_TOKEN),
			Arguments.of(salary + "-1", FARM_TOKEN), Arguments.of(salary + "abc", FARM_TOKEN),
			Arguments.of(salary + "9223372036854775808", FARM_TOKEN));
	}

	private record DatabaseState(long payerBalance, long workerBalance, long insurerBalance, long transactionCount,
								 long entryCount, long requestCount) {
	}
}