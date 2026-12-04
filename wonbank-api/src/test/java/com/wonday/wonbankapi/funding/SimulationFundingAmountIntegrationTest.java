package com.wonday.wonbankapi.funding;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Objects;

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
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("모의 자금 공급 금액 입력 검증 통합 테스트")
class SimulationFundingAmountIntegrationTest {

	private static final String URL = "/api/admin/simulation-fundings";
	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";
	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";
	private static final String PASSWORD = "TestPassword123!";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_funding_amount_test");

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

		properties.add("wonbank.outbox.enabled", () -> false);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private OutboxEventRepository events;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private ObjectMapper objectMapper;

	private Long accountId;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer administrator = new BankCustomer("admin01", passwordEncoder.encode(PASSWORD), "금액 검증 관리자",
			"01012345678", NationalityType.DOMESTIC, TestFixtures.nowUtc());

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);

		customers.saveAndFlush(administrator);

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("insurer01", passwordEncoder.encode(PASSWORD), "금액 검증 보험사",
				"0212345678", TestFixtures.nowUtc()));

		String accountNumber = "1005123456789";

		BankAccount account = BankAccount.openInsurerVerificationAccount(insurer, "020",
			crypto.encrypt("020", accountNumber), crypto.fingerprint("020", accountNumber), "6789",
			TestFixtures.nowUtc());

		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);

		accountId = accounts.saveAndFlush(account).getId();
	}

	@ParameterizedTest
	@ValueSource(strings = {"10000.75", "10000.0", "1e4", "\"10000\"", "null", "true", "[]", "{}", "0", "-1",
		"9223372036854775808", "-9223372036854775809"})
	@DisplayName("잘못된 금액은 400으로 거절하고 금융 기록과 이벤트를 남기지 않는다")
	void rejectsInvalidAmountWithoutWriting(String amountToken) throws Exception {
		AuthState auth = login();

		reject(auth, requestBody(amountToken));

		assertState(0L, 0L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"10000.75", "10000.0", "1e4", "\"10000\"", "null", "9223372036854775808"})
	@DisplayName("정상 충전 후 잘못된 금액은 400으로 거절하고 기존 거래와 이벤트를 유지한다")
	void rejectsInvalidAmountAfterSuccessfulFunding(String amountToken) throws Exception {

		AuthState auth = login();

		MvcResult first = send(auth, requestBody("10000"));

		assertThat(first.getResponse().getStatus()).isEqualTo(200);

		String transactionRef = readString(first, "$.transactionRef");

		assertState(10_000L, 1L);

		OutboxEvent original = events.findAll().getFirst();
		String originalEventRef = original.getEventRef();
		String originalPayload = original.getPayload();

		reject(auth, requestBody(amountToken));

		assertState(10_000L, 1L);

		assertThat(transactions.findAll().getFirst().getTransactionRef()).isEqualTo(transactionRef);

		OutboxEvent afterInvalidRequest = events.findAll().getFirst();

		assertThat(afterInvalidRequest.getEventRef()).isEqualTo(originalEventRef);
		assertThat(afterInvalidRequest.getPayload()).isEqualTo(originalPayload);

		// 잘못된 요청 이후에도 기존 정상 요청은 재조회할 수 있다.
		MvcResult replay = send(auth, requestBody("10000"));

		assertThat(replay.getResponse().getStatus()).isEqualTo(200);
		assertThat(readString(replay, "$.transactionRef")).isEqualTo(transactionRef);

		assertThat(objectMapper.readTree(replay.getResponse().getContentAsString())).isEqualTo(
			objectMapper.readTree(first.getResponse().getContentAsString()));

		assertState(10_000L, 1L);

		OutboxEvent afterReplay = events.findAll().getFirst();

		assertThat(afterReplay.getEventRef()).isEqualTo(originalEventRef);
		assertThat(afterReplay.getPayload()).isEqualTo(originalPayload);
	}

	@Test
	@DisplayName("금액이 누락되면 400으로 거절하고 금융 기록과 이벤트를 생성하지 않는다")
	void rejectsMissingAmount() throws Exception {
		AuthState auth = login();

		reject(auth, """
			{
			  "fundingRef": "%s",
			  "accountRef": "%s"
			}
			""".formatted(FUNDING_REF, ACCOUNT_REF));

		assertState(0L, 0L);
	}

	private void reject(AuthState auth, String body) throws Exception {
		mockMvc.perform(authorizedPost(auth, body))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	private MvcResult send(AuthState auth, String body) throws Exception {
		return mockMvc.perform(authorizedPost(auth, body)).andReturn();
	}

	private MockHttpServletRequestBuilder authorizedPost(AuthState auth, String body) {
		return post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body);
	}

	private String requestBody(String amountToken) {
		// JSON 토큰을 그대로 넣어 숫자·문자열·null 등을 구분한다.
		return """
			{
			  "fundingRef": "%s",
			  "accountRef": "%s",
			  "amount": %s
			}
			""".formatted(FUNDING_REF, ACCOUNT_REF, amountToken);
	}

	private void assertState(long expectedBalance, long expectedCount) {
		assertThat(accounts.findById(accountId).orElseThrow().getBalance()).isEqualTo(expectedBalance);

		assertThat(transactions.count()).isEqualTo(expectedCount);
		assertThat(entries.count()).isEqualTo(expectedCount);
		assertThat(requests.count()).isEqualTo(expectedCount);
		assertThat(events.count()).isEqualTo(expectedCount);

		for (BankTransaction transaction : transactions.findAll()) {
			OutboxEvent event = events.findByTransactionIdAndEventType(transaction.getId(),
				OutboxEvent.TRANSACTION_SUCCEEDED).orElseThrow();

			assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
			assertThat(event.getAttemptCount()).isZero();
		}
	}

	private AuthState login() throws Exception {
		AuthState beforeLogin = csrf(null);

		MvcResult result = mockMvc.perform(post("/api/auth/login").session(beforeLogin.session())
			.header(beforeLogin.headerName(), beforeLogin.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "loginId": "admin01",
				  "password": "%s"
				}
				""".formatted(PASSWORD))).andExpect(status().isNoContent()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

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

	private record AuthState(MockHttpSession session, String headerName, String token) {
		@Override
		public String toString() {
			return "AuthState[REDACTED]";
		}
	}
}