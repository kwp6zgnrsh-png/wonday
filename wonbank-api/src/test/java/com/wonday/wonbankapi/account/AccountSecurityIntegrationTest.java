package com.wonday.wonbankapi.account;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Objects;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

import jakarta.servlet.http.Cookie;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("계좌 개설 인증 및 CSRF 보안 통합 테스트")
class AccountSecurityIntegrationTest {

	private static final String LOGIN_ID = "securitytest";
	private static final String PASSWORD = "TestPassword123!";
	private static final String SESSION_COOKIE_NAME = "WONBANKSESSION";

	private static final String ENCRYPTION_KEY = randomKey();
	private static final String HMAC_KEY = randomKey();

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_account_security_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> ENCRYPTION_KEY);

		properties.add("wonbank.account.hmac-key", () -> HMAC_KEY);
		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.account.initialize-existing-key", () -> false);

		properties.add("server.servlet.session.cookie.name", () -> SESSION_COOKIE_NAME);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private Clock clock;

	@MockitoSpyBean
	private AccountNumberGenerator numberGenerator;

	@BeforeEach
	void prepareCustomer() {
		// 이 클래스 전용 테스트 DB의 데이터만 정리한다.
		accounts.deleteAll();
		customers.deleteAll();

		LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);

		BankCustomer customer = new BankCustomer(LOGIN_ID, passwordEncoder.encode(PASSWORD), "보안 테스트 고객", null,
			NationalityType.DOMESTIC, nowUtc);

		customers.saveAndFlush(customer);
	}

	@Test
	@DisplayName("미로그인 상태에서 CSRF 없이 계좌 개설을 요청하면 401을 반환한다")
	void anonymousWithoutCsrfReceives401() throws Exception {
		mockMvc.perform(post("/api/accounts")).andExpect(status().isUnauthorized());

		assertThat(accounts.count()).isZero();
	}

	@Test
	@DisplayName("미로그인 상태에서는 유효한 CSRF가 있어도 계좌 개설에 401을 반환한다")
	void anonymousWithValidCsrfReceives401() throws Exception {
		CsrfState csrf = csrf();

		mockMvc.perform(post("/api/accounts").session(csrf.session()).header(csrf.headerName(), csrf.token()))
			.andExpect(status().isUnauthorized());

		assertThat(accounts.count()).isZero();
	}

	@Test
	@DisplayName("로그인 상태에서 CSRF 없이 계좌 개설을 요청하면 403을 반환한다")
	void authenticatedWithoutCsrfReceives403() throws Exception {
		MockHttpSession session = login();

		mockMvc.perform(post("/api/accounts").session(session)).andExpect(status().isForbidden());

		assertThat(accounts.count()).isZero();
	}

	@Test
	@DisplayName("로그인 상태에서 잘못된 CSRF로 계좌 개설을 요청하면 403을 반환한다")
	void authenticatedWithInvalidCsrfReceives403() throws Exception {
		MockHttpSession session = login();
		CsrfState csrf = csrf(session);

		mockMvc.perform(post("/api/accounts").session(session).header(csrf.headerName(), "invalid-token"))
			.andExpect(status().isForbidden());

		assertThat(accounts.count()).isZero();
	}

	@Test
	@DisplayName("로그인 상태에서 유효한 CSRF로 요청하면 잔액 0원의 계좌를 개설한다")
	void authenticatedWithValidCsrfCreatesAccount() throws Exception {
		MockHttpSession session = login();
		CsrfState csrf = csrf(session);

		mockMvc.perform(post("/api/accounts").session(session).header(csrf.headerName(), csrf.token()))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.accountRef").isNotEmpty())
			.andExpect(jsonPath("$.bankCode").value("020"))
			.andExpect(jsonPath("$.balance").value(0))
			.andExpect(jsonPath("$.currency").value("KRW"))
			.andExpect(jsonPath("$.status").value("ACTIVE"));

		assertThat(accounts.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("로그아웃 후 이전 쿠키와 CSRF로 계좌 개설 및 본인 조회를 요청하면 401을 반환한다")
	void loggedOutRequestWithOldCookieAndCsrfReceives401() throws Exception {

		MockHttpSession session = login();
		CsrfState csrf = csrf(session);

		String oldSessionId = session.getId();

		mockMvc.perform(post("/api/auth/logout").session(session).header(csrf.headerName(), csrf.token()))
			.andExpect(status().isNoContent());

		assertThat(session.isInvalid()).isTrue();

		// 무효화된 세션은 연결하지 않고, 이전 쿠키와 토큰만 보낸다.
		mockMvc.perform(post("/api/accounts").cookie(new Cookie(SESSION_COOKIE_NAME, oldSessionId))
			.header(csrf.headerName(), csrf.token())).andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/auth/me").cookie(new Cookie(SESSION_COOKIE_NAME, oldSessionId)))
			.andExpect(status().isUnauthorized());

		assertThat(accounts.count()).isZero();
	}

	@Test
	@DisplayName("공개된 회원가입 및 로그인 API도 CSRF 없이는 403을 반환한다")
	void publicAuthEndpointsStillRequireCsrf() throws Exception {
		mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("계좌가 없는 고객의 목록 조회는 빈 배열을 반환하며 익명 조회는 401로 차단한다")
	void listsEmptyAccountsAndRejectsAnonymousRead() throws Exception {
		mockMvc.perform(get("/api/accounts")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/accounts").session(login()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	@DisplayName("두 고객이 각각 계좌를 개설해도 목록에는 본인 계좌만 마스킹하여 반환한다")
	void isolatesAccountListsByAuthenticatedCustomer() throws Exception {
		doReturn("1002123456789", "1002987654321").when(numberGenerator).generate(DepositType.SAVINGS_DEPOSIT);
		MockHttpSession firstSession = login();
		String firstRef = openAccount(firstSession);
		BankCustomer secondCustomer = new BankCustomer("otheruser", passwordEncoder.encode(PASSWORD), "다른 고객", null,
			NationalityType.DOMESTIC, LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS));
		customers.saveAndFlush(secondCustomer);
		MockHttpSession secondSession = login("otheruser");
		String secondRef = openAccount(secondSession);

		assertAccountList(firstSession, firstRef);
		assertAccountList(secondSession, secondRef);
		assertThat(firstRef).isNotEqualTo(secondRef);
	}

	@Test
	@DisplayName("본인 계좌 목록은 최근 개설 순서로 반환한다")
	void listsNewestAccountFirst() throws Exception {
		doReturn("1002123456789", "1002987654321").when(numberGenerator).generate(DepositType.SAVINGS_DEPOSIT);
		MockHttpSession session = login();
		String firstRef = openAccount(session);
		String secondRef = openAccount(session);
		mockMvc.perform(get("/api/accounts").session(session)).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].accountRef").value(secondRef))
			.andExpect(jsonPath("$[1].accountRef").value(firstRef));
	}

	@Test
	@DisplayName("동일 번호가 다시 생성되면 DB 제약으로 개설을 거부하고 계좌는 한 개만 유지한다")
	void rejectsDuplicateGeneratedNumber() throws Exception {
		doReturn("1002123456789").when(numberGenerator).generate(DepositType.SAVINGS_DEPOSIT);
		MockHttpSession session = login();
		openAccount(session);
		CsrfState csrf = csrf(session);
		mockMvc.perform(post("/api/accounts").session(session).header(csrf.headerName(), csrf.token()))
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_CONFLICT"));
		assertThat(accounts.count()).isEqualTo(1L);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("로그인 후 고객이 정지 또는 탈퇴하면 기존 세션으로 계좌 개설 및 조회를 할 수 없다")
	void rejectsInactiveCustomerWithExistingSession(CustomerStatus status) throws Exception {
		MockHttpSession session = login();
		CsrfState csrf = csrf(session);
		BankCustomer customer = customers.findByLoginId(LOGIN_ID).orElseThrow();
		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);
		mockMvc.perform(post("/api/accounts").session(session).header(csrf.headerName(), csrf.token()))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
		mockMvc.perform(get("/api/accounts").session(session)).andExpect(status().isForbidden());
		assertThat(accounts.count()).isZero();
	}

	private String openAccount(MockHttpSession session) throws Exception {
		CsrfState csrf = csrf(session);
		MvcResult result = mockMvc.perform(post("/api/accounts").session(session)
			.header(csrf.headerName(), csrf.token())).andExpect(status().isCreated()).andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.accountRef");
	}

	private void assertAccountList(MockHttpSession session, String accountRef) throws Exception {
		MvcResult result = mockMvc.perform(get("/api/accounts").session(session)).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].accountRef").value(accountRef))
			.andExpect(jsonPath("$[0].balance").value(0))
			.andExpect(jsonPath("$[0].accountNumber").doesNotExist())
			.andExpect(jsonPath("$[0].accountNumberCiphertext").doesNotExist())
			.andExpect(jsonPath("$[0].accountNumberHmac").doesNotExist()).andReturn();
		String maskedNumber = JsonPath.read(result.getResponse().getContentAsString(), "$[0].maskedAccountNumber");
		assertThat(maskedNumber).matches("\\*{4}-\\*{3}-\\*{2}[0-9]{4}");
	}

	private MockHttpSession login() throws Exception {
		return login(LOGIN_ID);
	}

	private MockHttpSession login(String loginId) throws Exception {
		CsrfState csrf = csrf();

		MvcResult result = mockMvc.perform(post("/api/auth/login").session(csrf.session())
			.header(csrf.headerName(), csrf.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "loginId": "%s",
				  "password": "%s"
				}
				""".formatted(loginId, PASSWORD))).andExpect(status().isNoContent()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		// 별도 요청에서 인증 정보가 복원되는지 확인한다.
		mockMvc.perform(get("/api/auth/me").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.loginId").value(loginId));

		return session;
	}

	private CsrfState csrf() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();

		return csrfState(result);
	}

	private CsrfState csrf(MockHttpSession session) throws Exception {
		MvcResult result = mockMvc.perform(get("/api/auth/csrf").session(session))
			.andExpect(status().isOk())
			.andReturn();

		return csrfState(result);
	}

	private CsrfState csrfState(MvcResult result) throws Exception {
		String body = result.getResponse().getContentAsString();

		String headerName = JsonPath.read(body, "$.headerName");
		String token = JsonPath.read(body, "$.token");

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		return new CsrfState(session, headerName, token);
	}

	private static String randomKey() {
		byte[] bytes = new byte[32];
		new SecureRandom().nextBytes(bytes);

		return Base64.getEncoder().encodeToString(bytes);
	}

	private record CsrfState(MockHttpSession session, String headerName, String token) {
		@Override
		public String toString() {
			return "CsrfState[REDACTED]";
		}
	}
}
