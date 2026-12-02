package com.wonday.wonbankapi.auth;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Objects;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("회원가입 로그인 본인 조회 로그아웃 통합 테스트")
class CustomerAuthIntegrationTest {

	private static final String PASSWORD = "TestPassword123!";
	private static final String PHONE = "01012345678";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_auth_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");
	}

	@Autowired
	private MockMvc mvc;

	@MockitoSpyBean
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private PasswordEncoder encoder;

	@BeforeEach
	void clearTestDatabase() {
		accounts.deleteAll();
		customers.deleteAll();
	}

	@Test
	@DisplayName("가입 후 세션으로 본인을 조회하고 로그아웃 후 접근을 차단한다")
	void completesAuthenticationLifecycle() throws Exception {
		CsrfState beforeLogin = signup();
		String originalSessionId = beforeLogin.session().getId();

		MockHttpSession session = login(beforeLogin, "testuser", PASSWORD);

		assertThat(session.getId()).isNotEqualTo(originalSessionId);

		SecurityContext context = (SecurityContext)session.getAttribute(
			HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);

		assertThat(context).isNotNull();
		assertThat(context.getAuthentication().getCredentials()).isNull();

		CustomerPrincipal principal = (CustomerPrincipal)context.getAuthentication().getPrincipal();

		assertThat(principal.getPassword()).isNull();

		mvc.perform(get("/api/auth/me").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.loginId").value("testuser"))
			.andExpect(jsonPath("$.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.password").doesNotExist())
			.andExpect(jsonPath("$.identityNumber").doesNotExist())
			.andExpect(jsonPath("$.identityCiphertext").doesNotExist())
			.andExpect(jsonPath("$.identityHmac").doesNotExist())
			.andExpect(jsonPath("$.id").doesNotExist());

		mvc.perform(post("/api/auth/logout").session(session).header(beforeLogin.headerName(), beforeLogin.token()))
			.andExpect(status().isForbidden());

		CsrfState afterLogin = csrf(session);

		mvc.perform(post("/api/auth/logout").session(session).header(afterLogin.headerName(), afterLogin.token()))
			.andExpect(status().isNoContent());

		assertThat(session.isInvalid()).isTrue();

		mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@ValueSource(strings = {"DOMESTIC", "FOREIGN"})
	@DisplayName("비밀번호·식별번호를 안전하게 저장하고 필수 전화번호를 유지한다")
	void persistsSafeSignupWithoutAutomaticLogin(String nationality) throws Exception {

		CsrfState csrf = csrf(null);

		mvc.perform(post("/api/auth/signup").session(csrf.session())
				.header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content(signupBody("testuser", PASSWORD, nationality)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("홍길동"))
			.andExpect(jsonPath("$.passwordHash").doesNotExist())
			.andExpect(jsonPath("$.password").doesNotExist())
			.andExpect(jsonPath("$.identityNumber").doesNotExist())
			.andExpect(jsonPath("$.identityCiphertext").doesNotExist())
			.andExpect(jsonPath("$.identityHmac").doesNotExist());

		BankCustomer saved = customers.findByLoginId("testuser").orElseThrow();

		assertThat(saved.getPhone()).isEqualTo(PHONE);
		assertThat(saved.passwordHash()).isNotEqualTo(PASSWORD);
		assertThat(encoder.matches(PASSWORD, saved.passwordHash())).isTrue();

		assertThat(saved.getIdentityType().name()).isEqualTo(
			nationality.equals("DOMESTIC") ? "RESIDENT_REGISTRATION_NUMBER" : "FOREIGN_REGISTRATION_NUMBER");

		assertThat(saved.hasRegisteredIdentity()).isTrue();

		assertThat(ReflectionTestUtils.getField(saved, "identityHmac")).isEqualTo(
			nationality.equals("DOMESTIC") ? TestFixtures.IDENTITY_HMAC_V1 : TestFixtures.FOREIGN_IDENTITY_HMAC_V1);

		assertThat(ReflectionTestUtils.getField(saved, "identityCiphertext")).asString()
			.startsWith("v1:")
			.doesNotContain(TestFixtures.IDENTITY_NUMBER);

		mvc.perform(get("/api/auth/me").session(csrf.session())).andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@ValueSource(strings = {"01012345678", "0212345678"})
	@DisplayName("숫자 10자리와 11자리 전화번호로 가입하고 입력값을 저장한다")
	void acceptsValidPhone(String phone) throws Exception {
		CsrfState csrf = csrf(null);

		String body = signupBody("testuser", PASSWORD, "DOMESTIC").replace(PHONE, phone);

		mvc.perform(post("/api/auth/signup").session(csrf.session())
			.header(csrf.headerName(), csrf.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isCreated());

		assertThat(customers.findByLoginId("testuser").orElseThrow().getPhone()).isEqualTo(phone);
	}

	@ParameterizedTest
	@MethodSource("invalidPhoneBodies")
	@DisplayName("전화번호 누락·null·빈 값·공백·형식 오류는 400이며 저장하지 않는다")
	void rejectsInvalidPhone(String body) throws Exception {
		CsrfState csrf = csrf(null);

		mvc.perform(post("/api/auth/signup").session(csrf.session())
			.header(csrf.headerName(), csrf.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertThat(customers.count()).isZero();
	}

	@Test
	@DisplayName("같은 로그인 ID의 재가입은 409이며 고객을 추가하지 않는다")
	void rejectsDuplicateSignup() throws Exception {
		CsrfState csrf = signup();

		mvc.perform(post("/api/auth/signup").session(csrf.session())
				.header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content(signupBody("testuser", PASSWORD, "DOMESTIC")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("LOGIN_ID_ALREADY_EXISTS"));

		assertThat(customers.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("아이디가 달라도 같은 식별번호로 재가입하면 409이다")
	void rejectsSameIdentityWithDifferentLoginId() throws Exception {
		CsrfState csrf = signup();

		String body = signupBody("anotheruser", PASSWORD, "DOMESTIC").replace(TestFixtures.IDENTITY_NUMBER,
			"000000-0000000");

		mvc.perform(post("/api/auth/signup").session(csrf.session())
				.header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("IDENTITY_ALREADY_REGISTERED"));

		assertThat(customers.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("사전 조회가 놓친 식별번호 중복은 DB 제약으로 거부하고 가입을 롤백한다")
	void translatesDatabaseIdentityConflict() throws Exception {
		CsrfState csrf = signup();

		doReturn(false).when(customers).existsByIdentityHmac(anyString());

		mvc.perform(post("/api/auth/signup").session(csrf.session())
				.header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content(signupBody("anotheruser", PASSWORD, "DOMESTIC")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("IDENTITY_ALREADY_REGISTERED"));

		assertThat(customers.count()).isEqualTo(1L);
		assertThat(customers.findByLoginId("anotheruser")).isEmpty();
	}

	@ParameterizedTest
	@MethodSource("invalidSignupBodies")
	@DisplayName("잘못된 가입 입력은 400이며 고객을 저장하지 않는다")
	void rejectsInvalidSignup(String body) throws Exception {
		CsrfState csrf = csrf(null);

		mvc.perform(post("/api/auth/signup").session(csrf.session())
			.header(csrf.headerName(), csrf.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertThat(customers.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"testuser", "missinguser"})
	@DisplayName("비밀번호 오류와 없는 ID는 같은 401이며 세션을 인증하지 않는다")
	void rejectsBadCredentials(String loginId) throws Exception {
		CsrfState csrf = signup();

		mvc.perform(post("/api/auth/login").session(csrf.session())
				.header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content(loginBody(loginId, "wrong-password")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

		mvc.perform(get("/api/auth/me").session(csrf.session())).andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객은 올바른 비밀번호로도 로그인할 수 없다")
	void rejectsInactiveLogin(CustomerStatus customerStatus) throws Exception {
		CsrfState csrf = signup();
		changeStatus(customerStatus);

		mvc.perform(post("/api/auth/login").session(csrf.session())
				.header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content(loginBody("testuser", PASSWORD)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
	}

	@Test
	@DisplayName("로그인 후 고객이 정지되면 기존 세션의 본인 조회도 차단한다")
	void checksCurrentCustomerStateAfterLogin() throws Exception {
		MockHttpSession session = login(signup(), "testuser", PASSWORD);
		changeStatus(CustomerStatus.SUSPENDED);

		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("로그인 후 고객이 삭제되면 기존 세션의 본인 조회를 차단한다")
	void rejectsDeletedCustomerSession() throws Exception {
		MockHttpSession session = login(signup(), "testuser", PASSWORD);
		customers.deleteAll();

		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("CSRF 없는 로그아웃은 403이며 로그인 세션을 유지한다")
	void failedLogoutDoesNotInvalidateSession() throws Exception {
		MockHttpSession session = login(signup(), "testuser", PASSWORD);

		mvc.perform(post("/api/auth/logout").session(session)).andExpect(status().isForbidden());

		assertThat(session.isInvalid()).isFalse();

		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk());
	}

	private void changeStatus(CustomerStatus status) {
		BankCustomer customer = customers.findByLoginId("testuser").orElseThrow();

		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);
	}

	private CsrfState signup() throws Exception {
		CsrfState csrf = csrf(null);

		mvc.perform(post("/api/auth/signup").session(csrf.session())
			.header(csrf.headerName(), csrf.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(signupBody("testuser", PASSWORD, "DOMESTIC"))).andExpect(status().isCreated());

		return csrf;
	}

	private MockHttpSession login(CsrfState csrf, String loginId, String password) throws Exception {
		MvcResult result = mvc.perform(post("/api/auth/login").session(csrf.session())
			.with(request -> {
				request.setRequestedSessionId(csrf.session().getId());
				request.setRequestedSessionIdValid(true);
				return request;
			})
			.header(csrf.headerName(), csrf.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(loginBody(loginId, password))).andExpect(status().isNoContent()).andReturn();

		return Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));
	}

	private CsrfState csrf(MockHttpSession session) throws Exception {
		MvcResult result = session == null ? mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn() :
			mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();

		String body = result.getResponse().getContentAsString();

		return new CsrfState(Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false)),
			JsonPath.read(body, "$.headerName"), JsonPath.read(body, "$.token"));
	}

	private static Stream<String> invalidPhoneBodies() {
		String valid = signupBody("testuser", PASSWORD, "DOMESTIC");
		String phoneField = "\"phone\":\"" + PHONE + "\"";

		return Stream.of(valid.replace(phoneField + ",", ""), valid.replace(phoneField, "\"phone\":null"),
			valid.replace(phoneField, "\"phone\":\"\""), valid.replace(phoneField, "\"phone\":\"   \""),
			valid.replace(PHONE, "010-1234-5678"), valid.replace(PHONE, "123456789"),
			valid.replace(PHONE, "012345678901"), valid.replace(PHONE, "010abcdefgh"));
	}

	private static Stream<String> invalidSignupBodies() {
		String valid = signupBody("testuser", PASSWORD, "DOMESTIC");

		return Stream.of(signupBody("x", PASSWORD, "DOMESTIC"), signupBody("testuser", "short", "DOMESTIC"),
			signupBody("testuser", "가".repeat(25), "DOMESTIC"), valid.replace("  홍길동  ", "   "),
			valid.replace("\"DOMESTIC\"", "null"), "{",
			valid.replace(",\"identityNumber\":\"" + TestFixtures.IDENTITY_NUMBER + "\"", ""),
			valid.replace("\"identityNumber\":\"" + TestFixtures.IDENTITY_NUMBER + "\"", "\"identityNumber\":null"),
			valid.replace(TestFixtures.IDENTITY_NUMBER, ""), valid.replace(TestFixtures.IDENTITY_NUMBER, "123"));
	}

	private static String signupBody(String loginId, String password, String nationality) {
		return """
			{"loginId":"%s","password":"%s","name":"  홍길동  ","phone":"%s","nationalityType":"%s","identityNumber":"%s"}
			""".formatted(loginId, password, PHONE, nationality, TestFixtures.IDENTITY_NUMBER);
	}

	private static String loginBody(String loginId, String password) {
		return """
			{"loginId":"%s","password":"%s"}
			""".formatted(loginId, password);
	}

	private record CsrfState(MockHttpSession session, String headerName, String token) {

		@Override
		public String toString() {
			return "CsrfState[REDACTED]";
		}
	}
}