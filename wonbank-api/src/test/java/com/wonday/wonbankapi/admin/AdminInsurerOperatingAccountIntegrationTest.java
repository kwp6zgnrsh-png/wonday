package com.wonday.wonbankapi.admin;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;

import jakarta.persistence.EntityManager;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Tag("integration")
@DisplayName("관리자 보험사 공용 계좌 생성 API 통합 테스트")
class AdminInsurerOperatingAccountIntegrationTest {

	@Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

	private static final String URL = "/api/admin/insurers/operating-accounts";

	private static final String PASSWORD = "TestPassword123!";

	private static final String OPERATING_NUMBER = "1005987654321";

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_admin_operating_test");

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

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private EntityManager entityManager;

	@MockitoSpyBean
	private BankAccountRepository accounts;

	@MockitoSpyBean
	private AccountNumberGenerator numberGenerator;

	private Long administratorId;
	private Long insurerId;
	private Long verificationAccountId;

	private String insurerRef;
	private String normalCustomerRef;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		jdbc.update("delete from honey_entry");
		jdbc.update("delete from honey_wallet");
		jdbc.update("delete from bank_notification");
		jdbc.update("delete from outbox_event");
		jdbc.update("delete from bank_entry");
		jdbc.update("delete from idempotency_request");
		jdbc.update("delete from bank_transaction");
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer administrator = individual("admin01");

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);

		administratorId = customers.saveAndFlush(administrator).getId();

		normalCustomerRef = customers.saveAndFlush(individual("user01")).getCustomerRef();

		BankCustomer insurer = BankCustomer.createCorporateCustomer("insurer01", passwordEncoder.encode(PASSWORD),
			"테스트 보험사", "0212345678", TestFixtures.nowUtc());

		insurer = customers.saveAndFlush(insurer);
		insurerId = insurer.getId();
		insurerRef = insurer.getCustomerRef();

		String verificationNumber = "1005123456789";

		BankAccount verification = BankAccount.openInsurerVerificationAccount(insurer, "020",
			crypto.encrypt("020", verificationNumber), crypto.fingerprint("020", verificationNumber), "6789",
			TestFixtures.nowUtc());

		// 인증 계좌 보존 여부를 검증하기 위한 테스트 잔액.
		verification.credit(100L);

		verificationAccountId = accounts.saveAndFlush(verification).getId();

		// 기존 인증 계좌와 충돌하지 않는 유효 번호로 고정한다.
		doReturn(OPERATING_NUMBER).when(numberGenerator).generate(DepositType.CORPORATE_FREE_DEPOSIT);
	}

	@Test
	@DisplayName("관리자는 별도 리워드 정산 계좌를 생성하고 중복 충전 없이 시연 재원을 공급한다")
	void provisionsAndFundsRewardPool() throws Exception {
		AuthState admin = login("admin01");
		String url = "/api/admin/rewards/pool-accounts";
		MvcResult first = mockMvc.perform(post(url).session(admin.session()).header(admin.headerName(), admin.token())
			.contentType(MediaType.APPLICATION_JSON).content(body(insurerRef))).andExpect(status().isCreated()).andReturn();
		String ref = readString(first, "$.accountRef");
		BankAccount pool = accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(insurerId, AccountType.REWARD_POOL).getFirst();
		assertThat(pool.getAccountRef()).isEqualTo(ref);
		assertThat(pool.getBalance()).isZero();
		String funding = "{\"fundingRef\":\"" + java.util.UUID.randomUUID() + "\",\"accountRef\":\"" + ref + "\",\"amount\":20000}";
		for (int i = 0; i < 2; i++) {
			mockMvc.perform(post("/api/admin/simulation-fundings").session(admin.session()).header(admin.headerName(), admin.token())
				.contentType(MediaType.APPLICATION_JSON).content(funding)).andExpect(status().isOk());
		}
		assertThat(accounts.findById(pool.getId()).orElseThrow().getBalance()).isEqualTo(20_000L);
		mockMvc.perform(post(url).session(admin.session()).header(admin.headerName(), admin.token())
			.contentType(MediaType.APPLICATION_JSON).content(body(insurerRef))).andExpect(status().isOk())
			.andExpect(jsonPath("$.accountRef").value(ref)).andExpect(jsonPath("$.accountCreated").value(false));
		assertThat(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(insurerId, AccountType.REWARD_POOL)).hasSize(1);
		assertThat(jdbc.queryForObject("select count(*) from honey_wallet", Integer.class)).isZero();
		String script = java.nio.file.Files.readString(java.nio.file.Path.of("docs/honey-demo-credit.sql"))
			.replace("{{CUSTOMER_REF}}", normalCustomerRef).replace("{{POOL_REF}}", ref)
			.replace("{{BUSINESS_REF}}", "demo:honey:integration:v1").replace("{{POINTS}}", "20000");
		runDemoScript(script);
		runDemoScript(script);
		assertThat(jdbc.queryForObject("select balance from honey_wallet", Long.class)).isEqualTo(20_000L);
		assertThat(jdbc.queryForObject("select count(*) from honey_entry", Long.class)).isEqualTo(1L);
		// 재원이 이미 미사용 포인트를 뒷받침하고 있으면 새 적립을 허용하지 않는다.
		runDemoScript(script.replace("demo:honey:integration:v1", "demo:honey:integration:v2"));
		assertThat(jdbc.queryForObject("select balance from honey_wallet", Long.class)).isEqualTo(20_000L);
		assertThat(jdbc.queryForObject("select count(*) from honey_entry", Long.class)).isEqualTo(1L);
		mockMvc.perform(post(url).session(admin.session()).contentType(MediaType.APPLICATION_JSON).content(body(insurerRef)))
			.andExpect(status().isForbidden());
		AuthState normal = login("user01");
		mockMvc.perform(post(url).session(normal.session()).header(normal.headerName(), normal.token())
			.contentType(MediaType.APPLICATION_JSON).content(body(insurerRef))).andExpect(status().isForbidden());
		mockMvc.perform(post(url).session(admin.session()).header(admin.headerName(), admin.token())
			.contentType(MediaType.APPLICATION_JSON).content(body(normalCustomerRef))).andExpect(status().isConflict());
	}

	@Test
	@DisplayName("관리자는 기존 보험사 고객 아래에 잔액 0원의 공용 계좌를 생성한다")
	void createsOperatingAccount() throws Exception {
		AuthState auth = login("admin01");

		MvcResult result = mockMvc.perform(create(auth, insurerRef))
			.andExpect(status().isCreated())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.customerRef").value(insurerRef))
			.andExpect(jsonPath("$.bankCode").value("020"))
			.andExpect(jsonPath("$.lastFour").value("4321"))
			.andExpect(jsonPath("$.accountCreated").value(true))
			.andReturn();

		BankAccount operating = onlyOperatingAccount();

		assertThat(operating.getAccountRef()).isEqualTo(readString(result, "$.accountRef"));
		assertThat(operating.getAccountType()).isEqualTo(AccountType.INSURER_OPERATING);
		assertThat(operating.getStatus()).isEqualTo(AccountStatus.ACTIVE);
		assertThat(operating.getCurrency()).isEqualTo("KRW");
		assertThat(operating.getBalance()).isZero();

		String ciphertext = (String)ReflectionTestUtils.getField(operating, "accountNumberCiphertext");

		assertThat(ciphertext).isNotNull();
		assertThat(crypto.decrypt("020", ciphertext)).isEqualTo(OPERATING_NUMBER);

		assertState(1);
	}

	@Test
	@DisplayName("같은 요청은 기존 공용 계좌와 잔액을 유지한다")
	void reusesExistingAccount() throws Exception {
		AuthState auth = login("admin01");

		MvcResult first = mockMvc.perform(create(auth, insurerRef)).andExpect(status().isCreated()).andReturn();

		BankAccount operating = onlyOperatingAccount();

		// 기존 잔액을 초기화하지 않는지 확인하기 위한 테스트 데이터.
		operating.credit(50_000L);
		accounts.saveAndFlush(operating);

		MvcResult second = mockMvc.perform(create(auth, insurerRef))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accountCreated").value(false))
			.andReturn();

		assertThat(readString(second, "$.accountRef")).isEqualTo(readString(first, "$.accountRef"));
		assertThat(onlyOperatingAccount().getBalance()).isEqualTo(50_000L);

		assertState(1);
	}

	@Test
	@DisplayName("동일 고객에 대한 동시 생성 요청은 공용 계좌 한 개만 생성한다")
	void concurrentRequestsCreateOneAccount() throws Exception {
		AuthState auth = login("admin01");

		List<MvcResult> results = concurrently(() -> mockMvc.perform(create(auth, insurerRef)).andReturn(),
			() -> mockMvc.perform(create(auth, insurerRef)).andReturn());

		List<Integer> statuses = results.stream().map(result -> result.getResponse().getStatus()).toList();

		assertThat(statuses).containsExactlyInAnyOrder(201, 200);

		assertThat(readString(results.get(0), "$.accountRef")).isEqualTo(readString(results.get(1), "$.accountRef"));

		assertState(1);
	}

	@Test
	@DisplayName("계좌 INSERT 후 실패하면 새 공용 계좌가 롤백된다")
	void insertFailureRollsBackAccount() throws Exception {
		AuthState auth = login("admin01");
		AtomicBoolean inserted = new AtomicBoolean();

		doAnswer(invocation -> {
			BankAccount account = invocation.getArgument(0);

			// 서비스의 실제 트랜잭션에서 INSERT를 실행한 후 실패를 주입한다.
			entityManager.persist(account);
			entityManager.flush();

			inserted.set(true);

			throw new IllegalStateException("테스트용 INSERT 이후 실패");
		}).when(accounts).saveAndFlush(any(BankAccount.class));

		mockMvc.perform(create(auth, insurerRef))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertThat(inserted.get()).isTrue();
		assertState(0);
	}

	@Test
	@DisplayName("비로그인 요청은 CSRF 토큰이 없어도 401로 거절한다")
	void rejectsAnonymousRequest() throws Exception {
		mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(insurerRef)))
			.andExpect(status().isUnauthorized());

		assertState(0);
	}

	@Test
	@DisplayName("일반 고객은 로그인과 CSRF가 유효해도 생성할 수 없다")
	void rejectsNormalCustomer() throws Exception {
		AuthState auth = login("user01");

		mockMvc.perform(create(auth, insurerRef)).andExpect(status().isForbidden());

		assertState(0);
	}

	@Test
	@DisplayName("관리자도 CSRF 토큰이 없으면 생성할 수 없다")
	void rejectsMissingCsrf() throws Exception {
		AuthState auth = login("admin01");

		mockMvc.perform(
				post(URL).session(auth.session()).contentType(MediaType.APPLICATION_JSON).content(body(insurerRef)))
			.andExpect(status().isForbidden());

		assertState(0);
	}

	@Test
	@DisplayName("관리자 권한 해제 후 기존 세션으로 생성할 수 없다")
	void rejectsRevokedAdministrator() throws Exception {
		AuthState auth = login("admin01");

		BankCustomer administrator = customers.findById(administratorId).orElseThrow();

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.CUSTOMER);
		customers.saveAndFlush(administrator);

		mockMvc.perform(create(auth, insurerRef))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		assertState(0);
	}

	@Test
	@DisplayName("존재하지 않는 고객은 404로 거절한다")
	void rejectsMissingInsurer() throws Exception {
		AuthState auth = login("admin01");

		mockMvc.perform(create(auth, "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		assertState(0);
	}

	@Test
	@DisplayName("개인 고객을 대상으로 보험사 공용 계좌를 생성할 수 없다")
	void rejectsIndividualOwner() throws Exception {
		AuthState auth = login("admin01");

		mockMvc.perform(create(auth, normalCustomerRef))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INSURER_ACCOUNT_CONFLICT"));

		assertState(0);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("비활성 보험사 고객에는 공용 계좌를 생성할 수 없다")
	void rejectsInactiveInsurer(CustomerStatus status) throws Exception {
		AuthState auth = login("admin01");

		BankCustomer insurer = customers.findById(insurerId).orElseThrow();

		ReflectionTestUtils.setField(insurer, "status", status);
		customers.saveAndFlush(insurer);

		mockMvc.perform(create(auth, insurerRef)).andExpect(status().isConflict());

		assertState(0);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"customerRef\": null}", "{\"customerRef\": \"\"}",
		"{\"customerRef\": \"invalid\"}"})
	@DisplayName("잘못된 고객 참조값은 400으로 거절한다")
	void rejectsInvalidRequest(String request) throws Exception {
		AuthState auth = login("admin01");

		mockMvc.perform(authorizedPost(auth, request))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertState(0);
	}

	@Test
	@DisplayName("지원하지 않는 Content-Type은 415로 거절한다")
	void rejectsUnsupportedContentType() throws Exception {
		AuthState auth = login("admin01");

		mockMvc.perform(post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.TEXT_PLAIN)
			.content(body(insurerRef))).andExpect(status().isUnsupportedMediaType());

		assertState(0);
	}

	private void runDemoScript(String script) {
		jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
			try (var statement = connection.createStatement()) {
				for (String sql : script.replaceAll("(?m)^--.*$", "").split(";")) {
					if (!sql.isBlank()) statement.execute(sql);
				}
			}
			return null;
		});
	}

	private BankCustomer individual(String loginId) {
		return new BankCustomer(loginId, passwordEncoder.encode(PASSWORD), "공용 계좌 테스트 고객", "01012345678",
			NationalityType.DOMESTIC, TestFixtures.nowUtc());
	}

	private BankAccount onlyOperatingAccount() {
		List<BankAccount> found = accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(insurerId,
			AccountType.INSURER_OPERATING);

		assertThat(found).hasSize(1);

		return found.getFirst();
	}

	private void assertState(int expectedOperatingCount) {
		assertThat(
			accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(insurerId, AccountType.INSURER_OPERATING)).hasSize(
			expectedOperatingCount);

		assertThat(accounts.count()).isEqualTo(1L + expectedOperatingCount);
		assertThat(customers.count()).isEqualTo(3L);

		BankAccount verification = accounts.findById(verificationAccountId).orElseThrow();

		assertThat(verification.getAccountType()).isEqualTo(AccountType.INSURER_VERIFICATION);
		assertThat(verification.getBalance()).isEqualTo(100L);
		assertThat(verification.getStatus()).isEqualTo(AccountStatus.ACTIVE);
	}

	private String body(String customerRef) {
		return """
			{
			  "customerRef": "%s"
			}
			""".formatted(customerRef);
	}

	private MockHttpServletRequestBuilder create(AuthState auth, String customerRef) {
		return authorizedPost(auth, body(customerRef));
	}

	private MockHttpServletRequestBuilder authorizedPost(AuthState auth, String request) {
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
			throw new IllegalStateException("동시 생성 시작 대기 시간 초과");
		}
	}

	private record AuthState(MockHttpSession session, String headerName, String token) {
		@Override
		public String toString() {
			return "AuthState[REDACTED]";
		}
	}
}