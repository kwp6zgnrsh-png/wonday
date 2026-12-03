package com.wonday.wonbankapi.admin;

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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("관리자 보험사 계좌 생성 Content-Type 통합 테스트")
class AdminInsurerAccountContentTypeIntegrationTest {

	private static final String URL = "/api/admin/insurers/verification-accounts";

	private static final String PASSWORD = "TestPassword123!";

	private static final String REQUEST = """
		{
		  "loginId": "insurer01",
		  "password": "InsurerPassword123!",
		  "name": "테스트 보험사",
		  "phone": "0212345678"
		}
		""";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_admin_content_type_test");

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
	private MockMvc mockMvc;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer administrator = new BankCustomer("admin01", passwordEncoder.encode(PASSWORD), "콘텐츠 유형 검증 관리자",
			"01012345678", NationalityType.DOMESTIC, TestFixtures.nowUtc());

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);

		customers.saveAndFlush(administrator);
	}

	@ParameterizedTest
	@ValueSource(strings = {"text/plain", "application/xml", "application/octet-stream",
		"application/x-www-form-urlencoded"})
	@DisplayName("미지원 Content-Type은 415로 거절하고 고객과 계좌를 생성하지 않는다")
	void rejectsUnsupportedContentType(String contentType) throws Exception {

		AuthState auth = login();

		long customerCountBefore = customers.count();
		long accountCountBefore = accounts.count();

		mockMvc.perform(post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.parseMediaType(contentType))
			.content(REQUEST)).andExpect(status().isUnsupportedMediaType());

		assertThat(customers.count()).isEqualTo(customerCountBefore);
		assertThat(accounts.count()).isEqualTo(accountCountBefore);
		assertThat(customers.findByLoginId("insurer01")).isEmpty();
	}

	@Test
	@DisplayName("동일한 관리자 세션에서 JSON 요청은 정상적으로 계좌를 생성한다")
	void acceptsJsonContentType() throws Exception {
		AuthState auth = login();

		mockMvc.perform(post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(REQUEST)).andExpect(status().isCreated()).andExpect(jsonPath("$.accountCreated").value(true));

		assertThat(customers.findByLoginId("insurer01")).isPresent();
		assertThat(customers.count()).isEqualTo(2L);
		assertThat(accounts.count()).isEqualTo(1L);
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

		// 로그인으로 교체된 토큰을 다시 발급받는다.
		return csrf(session);
	}

	private AuthState csrf(MockHttpSession session) throws Exception {
		MvcResult result;

		if (session == null) {
			result = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
		} else {
			result = mockMvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
		}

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