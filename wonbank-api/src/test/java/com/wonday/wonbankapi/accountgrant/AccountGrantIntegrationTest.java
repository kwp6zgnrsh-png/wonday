package com.wonday.wonbankapi.accountgrant;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("계좌 확인 동의 생성 API 통합 테스트")
class AccountGrantIntegrationTest {

	private static final String API = "/api/account-grants";
	private static final String PASSWORD = "TestPassword123!";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_account_grant_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		// 로컬 .env의 서버 토큰 설정에 영향을 받지 않는다.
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

	@Autowired
	private Clock clock;

	private BankCustomer customer;
	private BankAccount account;
	private ExternalMemberLink link;

	@BeforeEach
	void setUp() {
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		customer = saveCustomer("grantuser");

		account = saveAccount(customer, "1002123456789");

		link = links.saveAndFlush(
			new ExternalMemberLink(customer.getId(), ServiceCode.FARM, "42", nowUtc().minusDays(2)));
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("본인 연결과 계좌로 동의하면 연결의 서비스 구분으로 저장한다")
	void createsGrant(ServiceCode serviceCode) throws Exception {
		ReflectionTestUtils.setField(link, "serviceCode", serviceCode);
		links.saveAndFlush(link);

		CsrfState csrf = login();
		OffsetDateTime expiresAt = OffsetDateTime.now(clock).plusDays(1).truncatedTo(ChronoUnit.MICROS);

		MvcResult result = create(csrf, body(link.getId(), account.getAccountRef(), expiresAt)).andExpect(
				status().isCreated())
			.andExpect(jsonPath("$.grantRef").isNotEmpty())
			.andExpect(jsonPath("$.serviceCode").value(serviceCode.name()))
			.andExpect(jsonPath("$.accountRef").value(account.getAccountRef()))
			.andExpect(jsonPath("$.scope").value("ACCOUNT_VERIFY"))
			.andExpect(jsonPath("$.consentVersion").value("v1"))
			.andReturn();

		AccountAccessGrant saved = grants.findAll().getFirst();

		assertThat(saved.getCustomerId()).isEqualTo(customer.getId());
		assertThat(saved.getLinkId()).isEqualTo(link.getId());
		assertThat(saved.getAccountId()).isEqualTo(account.getId());

		assertThat(saved.getExpiresAt()).isEqualTo(expiresAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime());

		String grantedAt = JsonPath.read(result.getResponse().getContentAsString(), "$.grantedAt");

		assertThat(OffsetDateTime.parse(grantedAt).getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(grants.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("미로그인 요청은 CSRF 유무와 관계없이 401로 차단한다")
	void rejectsAnonymousRequests() throws Exception {
		mvc.perform(post(API).contentType(MediaType.APPLICATION_JSON).content(body()))
			.andExpect(status().isUnauthorized());

		CsrfState anonymous = csrf(null);

		create(anonymous, body()).andExpect(status().isUnauthorized());

		assertThat(grants.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("로그인 상태의 CSRF 누락과 불일치는 403으로 차단한다")
	void rejectsMissingOrInvalidCsrf(boolean invalidToken) throws Exception {

		CsrfState csrf = login();

		MockHttpServletRequestBuilder request = post(API).session(csrf.session())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body());

		if (invalidToken) {
			request.header(csrf.headerName(), "invalid-token");
		}

		mvc.perform(request).andExpect(status().isForbidden());

		assertThat(grants.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"link", "account"})
	@DisplayName("다른 고객의 회원 연결 또는 계좌에는 동의할 수 없다")
	void rejectsOtherCustomersResources(String resource) throws Exception {

		BankCustomer otherCustomer = saveCustomer("otheruser");

		BankAccount otherAccount = saveAccount(otherCustomer, "1002987654321");

		ExternalMemberLink otherLink = links.saveAndFlush(
			new ExternalMemberLink(otherCustomer.getId(), ServiceCode.FARM, "43", nowUtc().minusDays(2)));

		Long requestedLinkId = resource.equals("link") ? otherLink.getId() : link.getId();

		String requestedAccountRef =
			resource.equals("account") ? otherAccount.getAccountRef() : account.getAccountRef();

		create(login(), body(requestedLinkId, requestedAccountRef, null)).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		assertThat(grants.count()).isZero();
	}

	@Test
	@DisplayName("철회된 회원 연결에는 동의를 생성하지 않는다")
	void rejectsRevokedLink() throws Exception {
		link.revoke(nowUtc());
		links.saveAndFlush(link);

		create(login(), body()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRANT_CONFLICT"));

		assertThat(grants.count()).isZero();
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 폐쇄 계좌에는 동의를 생성하지 않는다")
	void rejectsInactiveAccount(AccountStatus status) throws Exception {

		ReflectionTestUtils.setField(account, "status", status);

		if (status == AccountStatus.CLOSED) {
			ReflectionTestUtils.setField(account, "closedAt", nowUtc());
		}

		accounts.saveAndFlush(account);

		create(login(), body()).andExpect(status().isConflict());

		assertThat(grants.count()).isZero();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("로그인 이후 정지 또는 탈퇴한 고객의 동의를 차단한다")
	void rejectsInactiveCustomer(CustomerStatus status) throws Exception {

		CsrfState csrf = login();

		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		create(csrf, body()).andExpect(status().isForbidden());

		assertThat(grants.count()).isZero();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("개인 고객이 아닌 경우 동의를 생성하지 않는다")
	void rejectsNonIndividualCustomer(CustomerType type) throws Exception {

		CsrfState csrf = login();

		ReflectionTestUtils.setField(customer, "customerType", type);
		customers.saveAndFlush(customer);

		create(csrf, body()).andExpect(status().isForbidden());

		assertThat(grants.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("미철회 동의가 있으면 만료 여부와 관계없이 중복 생성을 거부한다")
	void rejectsDuplicateGrant(boolean expired) throws Exception {
		AccountAccessGrant existing = existingGrant(expired);

		grants.saveAndFlush(existing);

		create(login(), body()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRANT_CONFLICT"));

		assertThat(grants.count()).isEqualTo(1L);

		assertThat(grants.findById(existing.getId()).orElseThrow().getRevokedAt()).isNull();
	}

	@Test
	@DisplayName("기존 동의를 철회한 뒤에는 같은 목적의 새 동의를 생성할 수 있다")
	void createsGrantAfterPreviousRevocation() throws Exception {
		AccountAccessGrant previous = existingGrant(false);
		previous.revoke(nowUtc());
		grants.saveAndFlush(previous);

		MvcResult result = create(login(), body()).andExpect(status().isCreated()).andReturn();

		String newRef = JsonPath.read(result.getResponse().getContentAsString(), "$.grantRef");

		assertThat(newRef).isNotEqualTo(previous.getGrantRef());
		assertThat(grants.count()).isEqualTo(2L);

		assertThat(grants.findById(previous.getId()).orElseThrow().getRevokedAt()).isNotNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing-link", "invalid-account-ref", "unsupported-scope", "wrong-version", "expired",
		"current-time", "missing-version", "missing-scope"})
	@DisplayName("잘못된 동의 입력과 과거 만료 시각은 400으로 거부한다")
	void rejectsInvalidRequest(String invalidCase) throws Exception {

		String request = switch (invalidCase) {
			case "missing-link" -> body().replace("\"linkId\":" + link.getId(), "\"linkId\":null");
			case "invalid-account-ref" -> body().replace(account.getAccountRef(), "invalid");
			case "unsupported-scope" -> body().replace("ACCOUNT_VERIFY", "TRANSFER");
			case "wrong-version" -> body().replace("\"v1\"", "\"v2\"");
			case "expired" -> body(link.getId(), account.getAccountRef(), OffsetDateTime.now(clock).minusDays(1));
			case "current-time" -> body(link.getId(), account.getAccountRef(), OffsetDateTime.now(clock));
			case "missing-version" -> body().replace("\"v1\"", "null");
			case "missing-scope" -> body().replace("\"ACCOUNT_VERIFY\"", "null");
			default -> throw new IllegalArgumentException("알 수 없는 테스트 입력");
		};

		create(login(), request).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertThat(grants.count()).isZero();
	}

	@Test
	@DisplayName("동시 생성 요청은 하나만 성공하고 다른 요청은 중복으로 거부한다")
	void serializesConcurrentCreation() throws Exception {
		CsrfState csrf = login();
		String requestBody = body();

		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<Integer> first = executor.submit(() -> {
				start.await();

				return create(csrf, requestBody).andReturn().getResponse().getStatus();
			});

			Future<Integer> second = executor.submit(() -> {
				start.await();

				return create(csrf, requestBody).andReturn().getResponse().getStatus();
			});

			start.countDown();

			Integer firstStatus = first.get(15, TimeUnit.SECONDS);
			Integer secondStatus = second.get(15, TimeUnit.SECONDS);

			assertThat(new Integer[] {firstStatus, secondStatus}).containsExactlyInAnyOrder(201, 409);

			assertThat(grants.count()).isEqualTo(1L);
		} finally {
			executor.shutdownNow();

			assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
		}
	}

	@Test
	@DisplayName("로그아웃 후 이전 CSRF 토큰으로 동의를 생성할 수 없다")
	void rejectsLoggedOutRequest() throws Exception {
		CsrfState csrf = login();

		mvc.perform(post("/api/auth/logout").session(csrf.session()).header(csrf.headerName(), csrf.token()))
			.andExpect(status().isNoContent());

		assertThat(csrf.session().isInvalid()).isTrue();

		mvc.perform(
				post(API).header(csrf.headerName(), csrf.token()).contentType(MediaType.APPLICATION_JSON).content(body()))
			.andExpect(status().isUnauthorized());

		assertThat(grants.count()).isZero();
	}

	private AccountAccessGrant existingGrant(boolean expired) {
		LocalDateTime now = nowUtc();

		return new AccountAccessGrant(link.getId(), customer.getId(), link.getServiceCode(), account.getId(),
			Scope.ACCOUNT_VERIFY, "v1", now.minusDays(1), expired ? now.minusHours(1) : now.plusHours(1));
	}

	private BankCustomer saveCustomer(String loginId) {
		BankCustomer saved = new BankCustomer(loginId, encoder.encode(PASSWORD), "동의 테스트 고객", "01012345678",
			NationalityType.DOMESTIC, nowUtc().minusDays(2));

		return customers.saveAndFlush(saved);
	}

	private BankAccount saveAccount(BankCustomer owner, String number) {
		BankAccount saved = BankAccount.openCustomerAccount(owner.getId(), "020", accountCrypto.encrypt("020", number),
			accountCrypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(2));

		return accounts.saveAndFlush(saved);
	}

	private CsrfState login() throws Exception {
		CsrfState anonymous = csrf(null);

		MvcResult result = mvc.perform(post("/api/auth/login").session(anonymous.session())
			.header(anonymous.headerName(), anonymous.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "loginId": "grantuser",
				  "password": "TestPassword123!"
				}
				""")).andExpect(status().isNoContent()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		return csrf(session);
	}

	private CsrfState csrf(MockHttpSession session) throws Exception {

		MockHttpServletRequestBuilder request = get("/api/auth/csrf");

		if (session != null) {
			request.session(session);
		}

		MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();

		String response = result.getResponse().getContentAsString();

		return new CsrfState(Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false)),
			JsonPath.read(response, "$.headerName"), JsonPath.read(response, "$.token"));
	}

	private org.springframework.test.web.servlet.ResultActions create(CsrfState csrf, String requestBody) throws
		Exception {
		return mvc.perform(post(API).session(csrf.session())
			.header(csrf.headerName(), csrf.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content(requestBody));
	}

	private String body() {
		return body(link.getId(), account.getAccountRef(), null);
	}

	private String body(Long linkId, String accountRef, OffsetDateTime expiresAt) {
		String expiryJson = expiresAt == null ? "null" : "\"" + expiresAt + "\"";

		return """
			{
			  "linkId":%d,
			  "accountRef":"%s",
			  "scope":"ACCOUNT_VERIFY",
			  "consentVersion":"v1",
			  "expiresAt":%s
			}
			""".formatted(linkId, accountRef, expiryJson);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private record CsrfState(MockHttpSession session, String headerName, String token) {

		@Override
		public String toString() {
			return "CsrfState[REDACTED]";
		}
	}
}
