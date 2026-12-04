package com.wonday.wonbankapi.transfer;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("이체 거절 응답의 수취 계좌 정보 노출 방지 통합 테스트")
class TransferRejectionIntegrationTest {

	private static final String URL = "/api/transfers";
	private static final String PASSWORD = "TestPassword123!";

	private static final String SOURCE_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String SOURCE_NUMBER = "1002000000001";
	private static final String ACTIVE_NUMBER = "1002000000002";
	private static final String SUSPENDED_NUMBER = "1002000000003";
	private static final String INACTIVE_OWNER_NUMBER = "1002000000004";
	private static final String MISSING_NUMBER = "1002000000099";

	private static final String EXPECTED_MESSAGE = "이체를 처리할 수 없습니다. 계좌 정보와 출금 가능 잔액을 확인해 주세요.";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_transfer_rejection_test");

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

	private Long sourceId;
	private Long activeId;
	private Long suspendedId;
	private Long inactiveOwnerAccountId;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer sender = createCustomer("sender01");
		BankCustomer recipient = createCustomer("receiver01");
		BankCustomer inactiveOwner = createCustomer("inactive01");

		BankAccount source = createAccount(sender.getId(), SOURCE_NUMBER);

		ReflectionTestUtils.setField(source, "accountRef", SOURCE_REF);

		sourceId = accounts.saveAndFlush(source).getId();

		activeId = createAccount(recipient.getId(), ACTIVE_NUMBER).getId();

		BankAccount suspended = createAccount(recipient.getId(), SUSPENDED_NUMBER);

		ReflectionTestUtils.setField(suspended, "status", AccountStatus.SUSPENDED);

		suspendedId = accounts.saveAndFlush(suspended).getId();

		inactiveOwnerAccountId = createAccount(inactiveOwner.getId(), INACTIVE_OWNER_NUMBER).getId();

		ReflectionTestUtils.setField(inactiveOwner, "status", CustomerStatus.SUSPENDED);

		customers.saveAndFlush(inactiveOwner);
	}

	@Test
	@DisplayName("잔액 0원에서는 미등록·정상·정지·소유자 정지 계좌의 응답이 동일하다")
	void zeroBalanceCannotDistinguishRecipients() throws Exception {
		AuthState auth = login();

		assertUniformRejections(auth, 0L, 0L);
	}

	@Test
	@DisplayName("정상 이체로 잔액이 0원이 된 뒤에도 거절 요청은 추가 이벤트를 만들지 않는다")
	void exhaustedBalanceCannotDistinguishRecipients() throws Exception {

		creditSourceForTest(1_000L);

		AuthState auth = login();

		mockMvc.perform(post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body("99999999-8888-4777-8666-555555555555", ACTIVE_NUMBER, 1_000L))).andExpect(status().isOk());

		assertBalances(0L, 1_000L);
		assertRecords(1L);

		assertUniformRejections(auth, 1_000L, 1L);
	}

	@Test
	@DisplayName("잔액이 충분한 정상 이체는 성공하고 이벤트를 한 건 저장한다")
	void validTransferStillSucceeds() throws Exception {
		creditSourceForTest(2_000L);

		AuthState auth = login();

		mockMvc.perform(post(URL).session(auth.session())
				.header(auth.headerName(), auth.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body("99999999-8888-4777-8666-555555555555", ACTIVE_NUMBER, 1_000L)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.amount").value(1000));

		assertBalances(1_000L, 1_000L);
		assertRecords(1L);
	}

	private void assertUniformRejections(AuthState auth, long expectedActiveBalance,
		long expectedTransactionCount) throws Exception {
		List<String> destinations = List.of(MISSING_NUMBER, ACTIVE_NUMBER, SUSPENDED_NUMBER, INACTIVE_OWNER_NUMBER);

		String firstResponseBody = null;

		for (int index = 0; index < destinations.size(); index++) {
			// 각 요청의 UUID를 달리하여 멱등성 충돌과 구분한다.
			String transferRef = new UUID(0L, index + 1L).toString();

			MvcResult result = mockMvc.perform(post(URL).session(auth.session())
					.header(auth.headerName(), auth.token())
					.contentType(MediaType.APPLICATION_JSON)
					.content(body(transferRef, destinations.get(index), 1_000L)))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.code").value("TRANSFER_REJECTED"))
				.andExpect(jsonPath("$.message").value(EXPECTED_MESSAGE))
				.andReturn();

			String responseBody = result.getResponse().getContentAsString();

			if (firstResponseBody == null) {
				firstResponseBody = responseBody;
			} else {
				assertThat(responseBody).as("수취 계좌에 따라 응답 본문이 달라지면 안 된다").isEqualTo(firstResponseBody);
			}

			assertBalances(0L, expectedActiveBalance);
			assertRecords(expectedTransactionCount);
		}
	}

	private void assertBalances(long expectedSourceBalance, long expectedActiveBalance) {
		assertThat(accounts.findById(sourceId).orElseThrow().getBalance()).isEqualTo(expectedSourceBalance);

		assertThat(accounts.findById(activeId).orElseThrow().getBalance()).isEqualTo(expectedActiveBalance);

		assertThat(accounts.findById(suspendedId).orElseThrow().getBalance()).isZero();

		assertThat(accounts.findById(inactiveOwnerAccountId).orElseThrow().getBalance()).isZero();
	}

	private void assertRecords(long expectedTransactionCount) {
		assertThat(transactions.count()).isEqualTo(expectedTransactionCount);
		assertThat(entries.count()).isEqualTo(expectedTransactionCount * 2);
		assertThat(requests.count()).isEqualTo(expectedTransactionCount);
		assertThat(events.count()).isEqualTo(expectedTransactionCount);
	}

	private BankCustomer createCustomer(String loginId) {
		return customers.saveAndFlush(
			new BankCustomer(loginId, passwordEncoder.encode(PASSWORD), "이체 검증 고객", "01012345678",
				NationalityType.DOMESTIC, TestFixtures.nowUtc()));
	}

	private BankAccount createAccount(Long customerId, String number) {
		return accounts.saveAndFlush(BankAccount.openCustomerAccount(customerId, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), TestFixtures.nowUtc()));
	}

	private void creditSourceForTest(long amount) {
		BankAccount source = accounts.findById(sourceId).orElseThrow();

		// 실제 충전 정책과 별개인 전용 테스트 데이터.
		source.credit(amount);

		accounts.saveAndFlush(source);
	}

	private String body(String transferRef, String destinationNumber, long amount) {
		return """
			{
			  "transferRef": "%s",
			  "sourceAccountRef": "%s",
			  "destinationBankCode": "020",
			  "destinationAccountNumber": "%s",
			  "amount": %d
			}
			""".formatted(transferRef, SOURCE_REF, destinationNumber, amount);
	}

	private AuthState login() throws Exception {
		AuthState beforeLogin = csrf(null);

		MvcResult result = mockMvc.perform(post("/api/auth/login").session(beforeLogin.session())
			.header(beforeLogin.headerName(), beforeLogin.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "loginId": "sender01",
				  "password": "%s"
				}
				""".formatted(PASSWORD))).andExpect(status().isNoContent()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		return csrf(session);
	}

	private AuthState csrf(MockHttpSession session) throws Exception {
		MvcResult result;

		if (session == null) {
			result = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
		} else {
			result = mockMvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
		}

		String responseBody = result.getResponse().getContentAsString();

		String headerName = JsonPath.read(responseBody, "$.headerName");

		String token = JsonPath.read(responseBody, "$.token");

		return new AuthState(Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false)), headerName,
			token);
	}

	private record AuthState(MockHttpSession session, String headerName, String token) {
		@Override
		public String toString() {
			return "AuthState[REDACTED]";
		}
	}
}