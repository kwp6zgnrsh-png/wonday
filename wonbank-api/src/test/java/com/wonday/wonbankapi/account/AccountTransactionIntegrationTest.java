package com.wonday.wonbankapi.account;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.onewon.service.OneWonTransferService;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("본인 계좌 거래 내역 API 통합 테스트")
class AccountTransactionIntegrationTest {

	private static final String SOURCE_REF =
		"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String FARM_TOKEN =
		"test-only-history-farm-token";
	private static final String INSURANCE_TOKEN =
		"test-only-history-insurance-token";

	private static final String NAME = "거래 조회 테스트 고객";
	private static final String PHONE = "01012345678";
	private static final String PASSWORD = "TestPassword123!";
	private static final String ACCOUNT_NUMBER = "1002123456789";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
		.withDatabaseName("wonbank_account_history_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add(
			"wonbank.account.encryption-key",
			() -> TestFixtures.key(11));
		properties.add(
			"wonbank.account.hmac-key",
			() -> TestFixtures.key(12));
		properties.add(
			"wonbank.account.initialize-existing-key",
			() -> false);

		properties.add(
			"wonbank.customer-identity.encryption-key",
			() -> TestFixtures.key(21));
		properties.add(
			"wonbank.customer-identity.hmac-key",
			() -> TestFixtures.key(22));

		properties.add(
			"wonbank.one-won.code-hmac-key",
			() -> TestFixtures.key(31));
		properties.add(
			"wonbank.one-won.source-account-ref",
			() -> SOURCE_REF);

		properties.add(
			"wonbank.member-link.farm-service-token",
			() -> FARM_TOKEN);
		properties.add(
			"wonbank.member-link.insurance-service-token",
			() -> INSURANCE_TOKEN);
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private ExternalMemberLinkRepository links;

	@Autowired
	private OneWonVerificationRepository verifications;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private AccountNumberCrypto accountCrypto;

	@Autowired
	private CustomerIdentityCrypto identityCrypto;

	@Autowired
	private PasswordEncoder encoder;

	@Autowired
	private OneWonTransferService transferService;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private Clock clock;

	@Autowired
	private OutboxEventRepository events;

	private BankCustomer customer;
	private BankAccount account;

	@BeforeEach
	void setUp() {
		verifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer insurer = new BankCustomer(
			"history-insurer",
			"unused-test-password-hash",
			"테스트 보험사",
			PHONE,
			NationalityType.DOMESTIC,
			nowUtc().minusDays(1));

		ReflectionTestUtils.setField(
			insurer, "customerType", CustomerType.CORPORATE);
		insurer = customers.saveAndFlush(insurer);

		BankAccount source = newAccount(insurer, "1005123456789");
		ReflectionTestUtils.setField(source, "accountRef", SOURCE_REF);
		ReflectionTestUtils.setField(
			source, "accountType", AccountType.INSURER_VERIFICATION);

		// 운영 충전 기능과 별개인 테스트 전용 재원이다.
		source.credit(100L);
		accounts.saveAndFlush(source);

		customer = saveIndividual(
			"historyuser", TestFixtures.IDENTITY_NUMBER);
		account = accounts.saveAndFlush(
			newAccount(customer, ACCOUNT_NUMBER));
	}

	@Test
	@DisplayName("거래가 없으면 빈 배열과 다음 페이지 없음 정보를 반환한다")
	void returnsEmptyHistory() throws Exception {
		AuthState auth = login();

		history(auth, account.getAccountRef())
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactions").isArray())
			.andExpect(jsonPath("$.transactions.length()").value(0))
			.andExpect(jsonPath("$.hasNext").value(false))
			.andExpect(jsonPath("$.nextCursor").value(nullValue()));
	}

	@Test
	@DisplayName("사용자가 거래 내역에서 인증번호를 확인하여 회원 연결을 완료한다")
	void completesVerificationUsingVisibleDepositorName() throws Exception {
		MvcResult started = mvc.perform(
				post("/api/internal/one-won-verifications")
					.header("Authorization", "Bearer " + FARM_TOKEN)
					.header("Idempotency-Key", "history-start")
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
						{
						  "externalMemberId": "42",
						  "name": "%s",
						  "nationalityType": "DOMESTIC",
						  "phone": "%s",
						  "identityNumber": "000000-0000000",
						  "bankCode": "020",
						  "accountNumber": "%s"
						}
						""".formatted(NAME, PHONE, ACCOUNT_NUMBER)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.code").doesNotExist())
			.andReturn();

		String verificationRef = JsonPath.read(
			started.getResponse().getContentAsString(), "$.verificationRef");

		AuthState auth = login();

		MvcResult historyResult = history(auth, account.getAccountRef())
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.transactions.length()").value(1))
			.andExpect(jsonPath("$.transactions[0].transactionType")
				.value("ONE_WON_VERIFICATION"))
			.andExpect(jsonPath("$.transactions[0].amountSigned").value(1))
			.andExpect(jsonPath("$.transactions[0].currency").value("KRW"))
			.andExpect(jsonPath("$.transactions[0].identityNumber").doesNotExist())
			.andExpect(jsonPath("$.transactions[0].codeHmac").doesNotExist())
			.andReturn();

		String json = historyResult.getResponse().getContentAsString();

		String depositorName =
			JsonPath.read(json, "$.transactions[0].depositorName");
		String recordedAt =
			JsonPath.read(json, "$.transactions[0].recordedAt");

		assertThat(depositorName).matches("원뱅킹[0-9]{6}");
		assertThat(OffsetDateTime.parse(recordedAt).getOffset())
			.isEqualTo(ZoneOffset.ofHours(9));

		// 인증번호는 시작 응답이나 DB 검증값이 아닌 사용자 조회 응답에서 읽는다.
		String code = depositorName.substring("원뱅킹".length());

		mvc.perform(
				post("/api/internal/one-won-verifications/{verificationRef}/confirm",
					verificationRef)
					.header("Authorization", "Bearer " + FARM_TOKEN)
					.header("Idempotency-Key", "history-confirm")
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
						{
						  "externalMemberId": "42",
						  "code": "%s"
						}
						""".formatted(code)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("VERIFIED"))
			.andExpect(jsonPath("$.accountRef").value(account.getAccountRef()));

		assertThat(links.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("원장 ID 내림차순으로 조회하고 커서로 중복 없이 다음 페이지를 반환한다")
	void paginatesHistoryWithoutDuplicates() throws Exception {
		BankTransaction oldest = createTransfer(account, "000001");
		BankTransaction middle = createTransfer(account, "000002");
		BankTransaction latest = createTransfer(account, "000003");

		Long oldestEntryId = creditEntryId(oldest, account);
		Long middleEntryId = creditEntryId(middle, account);
		Long latestEntryId = creditEntryId(latest, account);

		AuthState auth = login();

		mvc.perform(get(historyPath(account.getAccountRef()))
				.session(auth.session())
				.param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactions.length()").value(2))
			.andExpect(jsonPath("$.transactions[0].entryId").value(latestEntryId))
			.andExpect(jsonPath("$.transactions[1].entryId").value(middleEntryId))
			.andExpect(jsonPath("$.hasNext").value(true))
			.andExpect(jsonPath("$.nextCursor").value(middleEntryId));

		mvc.perform(get(historyPath(account.getAccountRef()))
				.session(auth.session())
				.param("size", "2")
				.param("cursor", middleEntryId.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactions.length()").value(1))
			.andExpect(jsonPath("$.transactions[0].entryId").value(oldestEntryId))
			.andExpect(jsonPath("$.hasNext").value(false))
			.andExpect(jsonPath("$.nextCursor").value(nullValue()));
	}

	@Test
	@DisplayName("요청 개수와 실제 건수가 같으면 다음 페이지가 없다")
	void returnsNoNextPageAtExactSize() throws Exception {
		createTransfer(account, "000001");
		createTransfer(account, "000002");

		AuthState auth = login();

		mvc.perform(get(historyPath(account.getAccountRef()))
				.session(auth.session())
				.param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactions.length()").value(2))
			.andExpect(jsonPath("$.hasNext").value(false))
			.andExpect(jsonPath("$.nextCursor").value(nullValue()));
	}

	@Test
	@DisplayName("같은 고객의 다른 계좌 거래가 섞이지 않는다")
	void isolatesHistoryBetweenOwnedAccounts() throws Exception {
		BankAccount another = accounts.saveAndFlush(
			newAccount(customer, "1002111111111"));

		BankTransaction ownTransaction = createTransfer(account, "000001");
		createTransfer(another, "000002");

		AuthState auth = login();

		history(auth, account.getAccountRef())
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactions.length()").value(1))
			.andExpect(jsonPath("$.transactions[0].transactionRef")
				.value(ownTransaction.getTransactionRef()))
			.andExpect(jsonPath("$.transactions[0].depositorName")
				.value("원뱅킹000001"));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("다른 고객의 계좌와 존재하지 않는 계좌는 모두 404이다")
	void rejectsUnownedOrMissingAccount(boolean existing) throws Exception {
		String requestedRef = UUID.randomUUID().toString();

		if (existing) {
			BankCustomer other =
				saveIndividual("otheruser", "0000000000001");
			BankAccount otherAccount = accounts.saveAndFlush(
				newAccount(other, "1002987654321"));

			createTransfer(otherAccount, "000002");
			requestedRef = otherAccount.getAccountRef();
		}

		history(login(), requestedRef)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("미로그인 요청은 서버 토큰을 보내도 401이다")
	void requiresCustomerSession(boolean withServiceToken) throws Exception {
		MockHttpServletRequestBuilder request =
			get(historyPath(account.getAccountRef()));

		if (withServiceToken) {
			request.header("Authorization", "Bearer " + FARM_TOKEN);
		}

		mvc.perform(request).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("로그아웃하면 거래 내역을 다시 조회할 수 없다")
	void rejectsHistoryAfterLogout() throws Exception {
		AuthState auth = login();

		history(auth, account.getAccountRef())
			.andExpect(status().isOk());

		mvc.perform(post("/api/auth/logout")
				.session(auth.session())
				.header(auth.headerName(), auth.token()))
			.andExpect(status().isNoContent());

		assertThat(auth.session().isInvalid()).isTrue();

		mvc.perform(get(historyPath(account.getAccountRef())))
			.andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@CsvSource({
		"size, 0",
		"size, -1",
		"size, 101",
		"size, abc",
		"cursor, 0",
		"cursor, -1",
		"cursor, abc"
	})
	@DisplayName("범위를 벗어나거나 숫자가 아닌 조회 조건은 400이다")
	void rejectsInvalidParameters(String name, String value) throws Exception {
		AuthState auth = login();

		mvc.perform(get(historyPath(account.getAccountRef()))
				.session(auth.session())
				.param(name, value))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	@DisplayName("UUID 형식이 아닌 계좌 참조값은 400이다")
	void rejectsMalformedAccountReference() throws Exception {
		history(login(), "invalid-reference")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@ParameterizedTest
	@EnumSource(
		value = CustomerStatus.class,
		names = {"SUSPENDED", "CLOSED"}
	)
	@DisplayName("로그인 이후 정지·해지된 고객의 조회를 차단한다")
	void rejectsUnavailableCustomer(CustomerStatus status) throws Exception {
		AuthState auth = login();

		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		history(auth, account.getAccountRef())
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
	}

	@ParameterizedTest
	@EnumSource(
		value = AccountStatus.class,
		names = {"SUSPENDED", "CLOSED"}
	)
	@DisplayName("본인 계좌는 정지·폐쇄 상태에서도 조회할 수 있다")
	void allowsHistoryForInactiveAccount(AccountStatus status) throws Exception {
		ReflectionTestUtils.setField(account, "status", status);

		if (status == AccountStatus.CLOSED) {
			ReflectionTestUtils.setField(account, "closedAt", nowUtc());
		}

		accounts.saveAndFlush(account);

		history(login(), account.getAccountRef())
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactions").isArray());
	}

	private ResultActions history(
		AuthState auth,
		String accountRef
	) throws Exception {
		return mvc.perform(get(historyPath(accountRef))
			.session(auth.session()));
	}

	private String historyPath(String accountRef) {
		return "/api/accounts/" + accountRef + "/transactions";
	}

	private BankTransaction createTransfer(
		BankAccount destination,
		String code
	) {
		TransactionTemplate transaction =
			new TransactionTemplate(transactionManager);

		return Objects.requireNonNull(transaction.execute(status ->
			transferService.transfer(
				ClientService.FARM,
				UUID.randomUUID().toString(),
				destination.getCustomerId(),
				destination.getId(),
				"원뱅킹" + code)));
	}

	private Long creditEntryId(
		BankTransaction transaction,
		BankAccount destination
	) {
		return entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId())
			.stream()
			.filter(entry -> entry.getAccountId().equals(destination.getId()))
			.findFirst()
			.orElseThrow()
			.getId();
	}

	private AuthState login() throws Exception {
		AuthState anonymous = csrf(null);

		MvcResult loginResult = mvc.perform(post("/api/auth/login")
				.session(anonymous.session())
				.header(anonymous.headerName(), anonymous.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{
					  "loginId": "historyuser",
					  "password": "TestPassword123!"
					}
					"""))
			.andExpect(status().isNoContent())
			.andReturn();

		MockHttpSession session = Objects.requireNonNull(
			(MockHttpSession)loginResult.getRequest().getSession(false));

		return csrf(session);
	}

	private AuthState csrf(MockHttpSession session) throws Exception {
		MockHttpServletRequestBuilder request = get("/api/auth/csrf");

		if (session != null) {
			request.session(session);
		}

		MvcResult result = mvc.perform(request)
			.andExpect(status().isOk())
			.andReturn();

		String json = result.getResponse().getContentAsString();

		return new AuthState(
			Objects.requireNonNull(
				(MockHttpSession)result.getRequest().getSession(false)),
			JsonPath.read(json, "$.headerName"),
			JsonPath.read(json, "$.token"));
	}

	private BankCustomer saveIndividual(
		String loginId,
		String identityNumber
	) {
		LocalDateTime createdAt = nowUtc().minusDays(1);

		BankCustomer saved = new BankCustomer(
			loginId,
			encoder.encode(PASSWORD),
			NAME,
			PHONE,
			NationalityType.DOMESTIC,
			createdAt);

		saved.registerIdentity(
			identityCrypto.encrypt(
				saved.getCustomerRef(), saved.getIdentityType(), identityNumber),
			identityCrypto.fingerprint(saved.getIdentityType(), identityNumber),
			createdAt);

		return customers.saveAndFlush(saved);
	}

	private BankAccount newAccount(BankCustomer owner, String number) {
		return BankAccount.openCustomerAccount(
			owner.getId(),
			"020",
			accountCrypto.encrypt("020", number),
			accountCrypto.fingerprint("020", number),
			number.substring(number.length() - 4),
			nowUtc().minusDays(1));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC))
			.truncatedTo(ChronoUnit.MICROS);
	}

	private record AuthState(
		MockHttpSession session,
		String headerName,
		String token
	) {

		@Override
		public String toString() {
			return "AuthState[REDACTED]";
		}
	}
}