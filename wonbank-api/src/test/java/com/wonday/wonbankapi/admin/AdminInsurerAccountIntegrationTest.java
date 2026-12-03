package com.wonday.wonbankapi.admin;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("관리자 보험사 인증 계좌 생성 API 통합 테스트")
class AdminInsurerAccountIntegrationTest {

	private static final String URL = "/api/admin/insurers/verification-accounts";

	private static final String ADMIN_LOGIN = "admin01";
	private static final String USER_LOGIN = "user01";
	private static final String LOGIN_PASSWORD = "LoginPassword123!";

	private static final String INSURER_LOGIN = "insurer01";
	private static final String INSURER_PASSWORD = "CompanyPassword123!";
	private static final String ACCOUNT_NUMBER = "1005123456789";

	private static final String REQUEST = """
		{
		  "loginId": "insurer01",
		  "password": "CompanyPassword123!",
		  "name": "테스트 보험사",
		  "phone": "0212345678"
		}
		""";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_admin_insurer_test");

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

		properties.add("wonbank.member-link.farm-service-token", () -> "admin-test-farm-token");
		properties.add("wonbank.member-link.insurance-service-token", () -> "admin-test-insurance-token");
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto accountCrypto;

	@Autowired
	private Clock clock;

	@MockitoSpyBean
	private BankAccountRepository accounts;

	@MockitoSpyBean
	private AccountNumberGenerator numberGenerator;

	private Long administratorId;

	@BeforeEach
	void setUp() {
		// 이 테스트 클래스 전용 MySQL 컨테이너의 데이터만 정리한다.
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer administrator = customer(ADMIN_LOGIN);
		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);

		administratorId = customers.saveAndFlush(administrator).getId();
		customers.saveAndFlush(customer(USER_LOGIN));

		// 성공 여부가 난수 충돌에 영향을 받지 않도록 고정한다.
		doReturn(ACCOUNT_NUMBER).when(numberGenerator).generate(DepositType.CORPORATE_FREE_DEPOSIT);
	}

	@Test
	@DisplayName("관리자는 잔액 0인 보험사 인증 계좌를 생성한다")
	void administratorCreatesAccount() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		MvcResult result = mockMvc.perform(create(auth, REQUEST))
			.andExpect(status().isCreated())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.accountCreated").value(true))
			.andExpect(jsonPath("$.bankCode").value("020"))
			.andExpect(jsonPath("$.lastFour").value("6789"))
			.andExpect(jsonPath("$.password").doesNotExist())
			.andExpect(jsonPath("$.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.accountNumber").doesNotExist())
			.andReturn();

		BankCustomer insurer = customers.findByLoginId(INSURER_LOGIN).orElseThrow();

		assertThat(insurer.getCustomerType()).isEqualTo(CustomerType.CORPORATE);
		assertThat(insurer.getCustomerRole()).isEqualTo(CustomerRole.CUSTOMER);
		assertThat(insurer.getStatus()).isEqualTo(CustomerStatus.ACTIVE);
		assertThat(passwordEncoder.matches(INSURER_PASSWORD, insurer.passwordHash())).isTrue();

		BankAccount account = onlyAccount(insurer);

		assertThat(account.getAccountType()).isEqualTo(AccountType.INSURER_VERIFICATION);
		assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
		assertThat(account.getCurrency()).isEqualTo("KRW");
		assertThat(account.getBalance()).isZero();

		String ciphertext = (String)ReflectionTestUtils.getField(account, "accountNumberCiphertext");

		assertThat(ciphertext).isNotNull();
		assertThat(accountCrypto.decrypt(account.getBankCode(), ciphertext)).isEqualTo(ACCOUNT_NUMBER);

		assertThat(readString(result, "$.customerRef")).isEqualTo(insurer.getCustomerRef());
		assertThat(readString(result, "$.accountRef")).isEqualTo(account.getAccountRef());
	}

	@Test
	@DisplayName("같은 요청을 다시 보내면 기존 계좌와 잔액을 유지한다")
	void repeatedRequestReusesAccount() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		MvcResult first = mockMvc.perform(create(auth, REQUEST)).andExpect(status().isCreated()).andReturn();

		BankCustomer insurer = customers.findByLoginId(INSURER_LOGIN).orElseThrow();
		BankAccount account = onlyAccount(insurer);

		// 기존 잔액 보존을 검증하기 위한 테스트 데이터다.
		account.credit(100L);
		accounts.saveAndFlush(account);

		MvcResult second = mockMvc.perform(create(auth, REQUEST))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accountCreated").value(false))
			.andReturn();

		assertThat(readString(second, "$.accountRef")).isEqualTo(readString(first, "$.accountRef"));
		assertThat(readString(second, "$.customerRef")).isEqualTo(readString(first, "$.customerRef"));

		assertThat(accounts.count()).isEqualTo(1L);
		assertThat(customers.count()).isEqualTo(3L);
		assertThat(onlyAccount(insurer).getBalance()).isEqualTo(100L);
	}

	@Test
	@DisplayName("비로그인 요청은 CSRF 토큰이 없어도 401을 반환한다")
	void anonymousWithoutCsrfIsUnauthorized() throws Exception {
		mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(REQUEST))
			.andExpect(status().isUnauthorized());

		assertNoInsurerCreated();
	}

	@Test
	@DisplayName("비로그인 요청은 유효한 CSRF 토큰이 있어도 401을 반환한다")
	void anonymousWithCsrfIsUnauthorized() throws Exception {
		AuthState anonymous = csrf(null);

		mockMvc.perform(create(anonymous, REQUEST)).andExpect(status().isUnauthorized());

		assertNoInsurerCreated();
	}

	@Test
	@DisplayName("서버 전용 Bearer 토큰은 관리자 로그인을 대체하지 못한다")
	void serviceTokenCannotReplaceAdministratorLogin() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer admin-test-farm-token")
			.contentType(MediaType.APPLICATION_JSON)
			.content(REQUEST)).andExpect(status().isUnauthorized());

		assertNoInsurerCreated();
	}

	@Test
	@DisplayName("일반 고객은 유효한 로그인 세션과 CSRF 토큰이 있어도 거절된다")
	void normalCustomerIsForbidden() throws Exception {
		AuthState auth = login(USER_LOGIN);

		mockMvc.perform(create(auth, REQUEST)).andExpect(status().isForbidden());

		assertNoInsurerCreated();
	}

	@Test
	@DisplayName("관리자도 CSRF 토큰 없이 계좌를 생성할 수 없다")
	void administratorWithoutCsrfIsForbidden() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(post(URL).session(auth.session()).contentType(MediaType.APPLICATION_JSON).content(REQUEST))
			.andExpect(status().isForbidden());

		assertNoInsurerCreated();
	}

	@Test
	@DisplayName("관리자의 CSRF 토큰이 잘못되면 계좌를 생성하지 않는다")
	void administratorWithInvalidCsrfIsForbidden() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(post(URL).session(auth.session())
			.header(auth.headerName(), "invalid-token")
			.contentType(MediaType.APPLICATION_JSON)
			.content(REQUEST)).andExpect(status().isForbidden());

		assertNoInsurerCreated();
	}

	@Test
	@DisplayName("DB에서 관리자 권한을 해제하면 기존 관리자 세션도 거절된다")
	void revokedAdministratorIsForbidden() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		BankCustomer administrator = customers.findById(administratorId).orElseThrow();

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.CUSTOMER);
		customers.saveAndFlush(administrator);

		SecurityContext context = (SecurityContext)auth.session()
			.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);

		assertThat(context).isNotNull();
		assertThat(context.getAuthentication().getAuthorities()).extracting(authority -> authority.getAuthority())
			.contains("ROLE_ADMIN");

		mockMvc.perform(create(auth, REQUEST))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		assertNoInsurerCreated();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("관리자가 정지 또는 탈퇴 상태가 되면 기존 세션도 거절된다")
	void inactiveAdministratorIsForbidden(CustomerStatus customerStatus) throws Exception {

		AuthState auth = login(ADMIN_LOGIN);

		BankCustomer administrator = customers.findById(administratorId).orElseThrow();

		ReflectionTestUtils.setField(administrator, "status", customerStatus);
		customers.saveAndFlush(administrator);

		mockMvc.perform(create(auth, REQUEST))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		assertNoInsurerCreated();
	}

	@Test
	@DisplayName("로그인한 관리자가 DB에서 삭제되면 재로그인을 요구한다")
	void deletedAdministratorIsUnauthorized() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		customers.deleteById(administratorId);
		customers.flush();

		mockMvc.perform(create(auth, REQUEST))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		assertThat(customers.findByLoginId(INSURER_LOGIN)).isEmpty();
		assertThat(accounts.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", """
		{
		  "loginId": "insurer01",
		  "password": "CompanyPassword123!",
		  "name": "테스트 보험사"
		}
		""", """
		{
		  "loginId": "insurer01",
		  "password": "short",
		  "name": "테스트 보험사",
		  "phone": "0212345678"
		}
		""", """
		{
		  "loginId": "insurer01",
		  "password": "CompanyPassword123!",
		  "name": " ",
		  "phone": "0212345678"
		}
		"""})
	@DisplayName("잘못된 생성 요청은 400을 반환하고 데이터를 저장하지 않는다")
	void invalidRequestIsBadRequest(String request) throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		mockMvc.perform(create(auth, request))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertNoInsurerCreated();
	}

	@Test
	@DisplayName("기존 개인 고객의 로그인 ID로 보험사 계좌를 만들 수 없다")
	void individualLoginConflict() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);
		String request = REQUEST.replace(INSURER_LOGIN, USER_LOGIN);

		mockMvc.perform(create(auth, request))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INSURER_ACCOUNT_CONFLICT"));

		BankCustomer customer = customers.findByLoginId(USER_LOGIN).orElseThrow();

		assertThat(customer.getCustomerType()).isEqualTo(CustomerType.INDIVIDUAL);
		assertNoInsurerCreated();
	}

	@ParameterizedTest
	@ValueSource(strings = {"password", "name", "phone"})
	@DisplayName("기존 보험사 정보와 다른 요청은 기존 고객과 계좌를 변경하지 않는다")
	void existingInsurerMismatchIsConflict(String changedField) throws Exception {

		AuthState auth = login(ADMIN_LOGIN);

		MvcResult first = mockMvc.perform(create(auth, REQUEST)).andExpect(status().isCreated()).andReturn();

		String changedRequest = switch (changedField) {
			case "password" -> REQUEST.replace(INSURER_PASSWORD, "DifferentPassword123!");
			case "name" -> REQUEST.replace("테스트 보험사", "다른 보험사");
			case "phone" -> REQUEST.replace("0212345678", "0212345679");
			default -> throw new IllegalArgumentException(changedField);
		};

		mockMvc.perform(create(auth, changedRequest))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INSURER_ACCOUNT_CONFLICT"));

		BankCustomer insurer = customers.findByLoginId(INSURER_LOGIN).orElseThrow();

		assertThat(insurer.getName()).isEqualTo("테스트 보험사");
		assertThat(insurer.getPhone()).isEqualTo("0212345678");
		assertThat(passwordEncoder.matches(INSURER_PASSWORD, insurer.passwordHash())).isTrue();

		assertThat(onlyAccount(insurer).getAccountRef()).isEqualTo(readString(first, "$.accountRef"));
		assertThat(accounts.count()).isEqualTo(1L);
		assertThat(customers.count()).isEqualTo(3L);
	}

	@Test
	@DisplayName("동일한 동시 요청은 고객과 계좌를 한 건만 생성한다")
	void concurrentRequestsCreateOneAccount() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try {
			Future<MvcResult> first = executor.submit(() -> {
				ready.countDown();
				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("시작 신호 대기 시간 초과");
				}
				return mockMvc.perform(create(auth, REQUEST)).andReturn();
			});

			Future<MvcResult> second = executor.submit(() -> {
				ready.countDown();
				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("시작 신호 대기 시간 초과");
				}
				return mockMvc.perform(create(auth, REQUEST)).andReturn();
			});

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			MvcResult firstResult = first.get(30, TimeUnit.SECONDS);
			MvcResult secondResult = second.get(30, TimeUnit.SECONDS);

			assertThat(List.of(firstResult.getResponse().getStatus(),
				secondResult.getResponse().getStatus())).containsExactlyInAnyOrder(201, 200);

			assertThat(readString(firstResult, "$.accountRef")).isEqualTo(readString(secondResult, "$.accountRef"));
			assertThat(readString(firstResult, "$.customerRef")).isEqualTo(readString(secondResult, "$.customerRef"));

			assertThat(accounts.count()).isEqualTo(1L);
			assertThat(customers.count()).isEqualTo(3L);
		} finally {
			start.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("계좌 저장이 실패하면 같은 트랜잭션의 보험사 고객 생성도 롤백된다")
	void accountFailureRollsBackCustomer() throws Exception {
		AuthState auth = login(ADMIN_LOGIN);

		doThrow(new IllegalStateException("테스트용 계좌 저장 실패")).when(accounts).saveAndFlush(any(BankAccount.class));

		mockMvc.perform(create(auth, REQUEST))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertNoInsurerCreated();
	}

	private BankCustomer customer(String loginId) {
		LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);

		return new BankCustomer(loginId, passwordEncoder.encode(LOGIN_PASSWORD), "관리자 API 테스트 고객", "01012345678",
			NationalityType.DOMESTIC, nowUtc);
	}

	private BankAccount onlyAccount(BankCustomer insurer) {
		List<BankAccount> found = accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(insurer.getId(),
			AccountType.INSURER_VERIFICATION);

		assertThat(found).hasSize(1);
		return found.getFirst();
	}

	private void assertNoInsurerCreated() {
		assertThat(customers.findByLoginId(INSURER_LOGIN)).isEmpty();
		assertThat(customers.count()).isEqualTo(2L);
		assertThat(accounts.count()).isZero();
	}

	private MockHttpServletRequestBuilder create(AuthState auth, String request) {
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
				""".formatted(loginId, LOGIN_PASSWORD))).andExpect(status().isNoContent()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		mockMvc.perform(get("/api/auth/me").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.loginId").value(loginId));

		// 로그인 과정에서 CSRF 토큰이 교체되므로 다시 발급받는다.
		return csrf(session);
	}

	private AuthState csrf(MockHttpSession session) throws Exception {
		MockHttpServletRequestBuilder request = get("/api/auth/csrf");

		if (session != null) {
			request.session(session);
		}

		MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();

		MockHttpSession resultSession = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		return new AuthState(resultSession, readString(result, "$.headerName"), readString(result, "$.token"));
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