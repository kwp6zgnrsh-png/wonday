package com.wonday.wonbankapi.accountgrant;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("계좌 동의 만료 시각 MySQL 통합 테스트")
class AccountGrantExpiryIntegrationTest {

	private static final String API = "/api/account-grants";
	private static final String PASSWORD = "TestPassword123!";

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_grant_expiry_test");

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

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private ExternalMemberLinkRepository links;

	@Autowired
	private AccountAccessGrantRepository grants;

	@Autowired
	private AccountNumberCrypto accountCrypto;

	@Autowired
	private PasswordEncoder encoder;

	private BankAccount account;
	private ExternalMemberLink link;

	@BeforeEach
	void setUp() {
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer customer = customers.saveAndFlush(
			new BankCustomer("expiryuser", encoder.encode(PASSWORD), "만료 검증 고객", "01012345678",
				NationalityType.DOMESTIC, TestFixtures.nowUtc()));

		String accountNumber = TestFixtures.ACCOUNT_NUMBER;

		account = accounts.saveAndFlush(
			BankAccount.openCustomerAccount(customer.getId(), "020", accountCrypto.encrypt("020", accountNumber),
				accountCrypto.fingerprint("020", accountNumber), "6789", TestFixtures.nowUtc()));

		// 이 테스트는 동의 생성의 날짜 검증에 집중한다.
		// 회원 연결이 완료된 상태를 테스트 데이터로 구성한다.
		link = links.saveAndFlush(
			new ExternalMemberLink(customer.getId(), ServiceCode.FARM, "42", TestFixtures.nowUtc()));
	}

	@ParameterizedTest
	@MethodSource("validMaximumDates")
	@DisplayName("UTC 최대 시각을 실제 MySQL에 마이크로초 정밀도로 저장한다")
	void storesMaximumExpiry(OffsetDateTime input) throws Exception {
		MvcResult result = create(input).andExpect(status().isCreated()).andReturn();

		assertThat(grants.count()).isEqualTo(1L);

		AccountAccessGrant saved = grants.findAll().getFirst();

		assertThat(saved.getExpiresAt()).isEqualTo(MYSQL_MAX);
		assertThat(saved.getExpiresAt().getNano()).isEqualTo(999_999_000);

		String responseExpiry = JsonPath.read(result.getResponse().getContentAsString(), "$.expiresAt");

		OffsetDateTime parsed = OffsetDateTime.parse(responseExpiry);

		assertThat(parsed.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(parsed.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()).isEqualTo(MYSQL_MAX);
	}

	static Stream<OffsetDateTime> validMaximumDates() {
		OffsetDateTime maximum = MYSQL_MAX.atOffset(ZoneOffset.UTC);

		return Stream.of(maximum, maximum.withOffsetSameInstant(ZoneOffset.ofHours(9)),
			maximum.withOffsetSameInstant(ZoneOffset.ofHours(-9)), maximum.withNano(999_999_999));
	}

	@ParameterizedTest
	@MethodSource("invalidDates")
	@DisplayName("UTC 저장 범위 초과와 변환 오버플로 요청은 400이며 저장하지 않는다")
	void rejectsOutOfRangeExpiry(OffsetDateTime input) throws Exception {
		create(input).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertThat(grants.count()).isZero();
	}

	static Stream<OffsetDateTime> invalidDates() {
		return Stream.of(OffsetDateTime.parse("9999-12-31T23:59:59-01:00"),
			MYSQL_MAX.plusNanos(1000).atOffset(ZoneOffset.UTC),
			LocalDateTime.of(1000, 1, 1, 0, 0).atOffset(ZoneOffset.ofHours(1)),
			OffsetDateTime.of(LocalDateTime.MAX, ZoneOffset.ofHours(-18)),
			OffsetDateTime.of(LocalDateTime.MIN, ZoneOffset.ofHours(18)));
	}

	@Test
	@DisplayName("만료 시각이 null인 기존 계약도 유지한다")
	void allowsNoExpiry() throws Exception {
		create(null).andExpect(status().isCreated()).andExpect(jsonPath("$.expiresAt").value(nullValue()));

		assertThat(grants.findAll().getFirst().getExpiresAt()).isNull();
	}

	private ResultActions create(OffsetDateTime expiresAt) throws Exception {
		AuthState auth = login();
		String expiryJson = expiresAt == null ? "null" : "\"" + expiresAt + "\"";

		return mvc.perform(post(API).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "linkId": %d,
				  "accountRef": "%s",
				  "scope": "ACCOUNT_VERIFY",
				  "consentVersion": "v1",
				  "expiresAt": %s
				}
				""".formatted(link.getId(), account.getAccountRef(), expiryJson)));
	}

	private AuthState login() throws Exception {
		AuthState anonymous = csrf(null);

		MvcResult result = mvc.perform(post("/api/auth/login").session(anonymous.session()).with(request -> {
			request.setRequestedSessionId(anonymous.session().getId());
			request.setRequestedSessionIdValid(true);
			return request;
		}).header(anonymous.headerName(), anonymous.token()).contentType(MediaType.APPLICATION_JSON).content("""
			{
			  "loginId": "expiryuser",
			  "password": "TestPassword123!"
			}
			""")).andExpect(status().isNoContent()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		return csrf(session);
	}

	private AuthState csrf(MockHttpSession session) throws Exception {
		MockHttpServletRequestBuilder request = get("/api/auth/csrf");

		if (session != null) {
			request.session(session);
		}

		MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();

		String json = result.getResponse().getContentAsString();

		return new AuthState(Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false)),
			JsonPath.read(json, "$.headerName"), JsonPath.read(json, "$.token"));
	}

	private record AuthState(MockHttpSession session, String headerName, String token) {

		@Override
		public String toString() {
			return "AuthState[REDACTED]";
		}
	}
}