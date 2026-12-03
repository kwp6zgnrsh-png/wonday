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
import java.util.UUID;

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
import org.springframework.test.web.servlet.ResultActions;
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
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("계좌 동의 목록 조회·철회 API 통합 테스트")
class AccountGrantLifecycleIntegrationTest {

	private static final String API = "/api/account-grants";
	private static final String PASSWORD = "TestPassword123!";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_grant_lifecycle_test");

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
		link = saveLink(customer, "42");
	}

	@Test
	@DisplayName("동의가 없으면 빈 JSON 배열을 반환한다")
	void returnsEmptyArray() throws Exception {
		CsrfState session = login();

		mvc.perform(get(API).session(session.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	@DisplayName("본인 동의만 최신순으로 조회하고 만료·철회 이력을 포함한다")
	void listsOnlyOwnedHistoryInDescendingOrder() throws Exception {
		LocalDateTime now = nowUtc();

		AccountAccessGrant revoked = newGrant(customer, link, account, null);
		revoked.revoke(now.minusHours(1));
		grants.saveAndFlush(revoked);

		BankAccount secondAccount = saveAccount(customer, "1002111111111");

		AccountAccessGrant expired = grants.saveAndFlush(newGrant(customer, link, secondAccount, now.minusDays(1)));

		AccountAccessGrant active = grants.saveAndFlush(newGrant(customer, link, account, now.plusDays(1)));

		BankCustomer other = saveCustomer("otheruser");
		BankAccount otherAccount = saveAccount(other, "1002987654321");
		ExternalMemberLink otherLink = saveLink(other, "43");

		grants.saveAndFlush(newGrant(other, otherLink, otherAccount, null));

		CsrfState session = login();

		MvcResult result = mvc.perform(get(API).session(session.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].grantRef").value(active.getGrantRef()))
			.andExpect(jsonPath("$[0].accountRef").value(account.getAccountRef()))
			.andExpect(jsonPath("$[1].grantRef").value(expired.getGrantRef()))
			.andExpect(jsonPath("$[1].accountRef").value(secondAccount.getAccountRef()))
			.andExpect(jsonPath("$[2].grantRef").value(revoked.getGrantRef()))
			.andExpect(jsonPath("$[2].accountRef").value(account.getAccountRef()))
			.andReturn();

		String response = result.getResponse().getContentAsString();

		String expiresAt = JsonPath.read(response, "$[1].expiresAt");
		String revokedAt = JsonPath.read(response, "$[2].revokedAt");

		assertThat(OffsetDateTime.parse(expiresAt)).isEqualTo(toKst(expired.getExpiresAt()));
		assertThat(OffsetDateTime.parse(revokedAt)).isEqualTo(toKst(revoked.getRevokedAt()));

		assertThat(OffsetDateTime.parse(expiresAt).getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(OffsetDateTime.parse(revokedAt).getOffset()).isEqualTo(ZoneOffset.ofHours(9));
	}

	@Test
	@DisplayName("미로그인 상태의 목록 조회는 401로 차단한다")
	void rejectsAnonymousList() throws Exception {
		mvc.perform(get(API)).andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("로그인 이후 정지·해지된 고객의 목록 조회는 403이다")
	void rejectsUnavailableCustomerList(CustomerStatus status) throws Exception {
		CsrfState session = login();

		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		mvc.perform(get(API).session(session.session())).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("본인 동의를 철회하면 행은 유지하고 철회 시각을 저장한다")
	void revokesOwnedGrant() throws Exception {
		AccountAccessGrant grant = grants.saveAndFlush(newGrant(customer, link, account, null));
		CsrfState session = login();

		LocalDateTime before = nowUtc();

		revoke(session, grant.getGrantRef()).andExpect(status().isNoContent()).andExpect(content().string(""));

		LocalDateTime after = nowUtc();
		AccountAccessGrant saved = reload(grant);

		assertThat(saved.getRevokedAt()).isNotNull();
		assertThat(saved.getRevokedAt()).isBetween(before, after);
		assertThat(saved.isUsableAt(after)).isFalse();
		assertThat(grants.count()).isEqualTo(1L);

		// 철회 후에도 조회 이력에는 남아야 한다.
		mvc.perform(get(API).session(session.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].grantRef").value(grant.getGrantRef()))
			.andExpect(jsonPath("$[0].revokedAt").isNotEmpty());
	}

	@Test
	@DisplayName("같은 동의를 반복 철회해도 204이며 최초 철회 시각을 유지한다")
	void repeatedlyRevokesGrant() throws Exception {
		AccountAccessGrant grant = grants.saveAndFlush(newGrant(customer, link, account, null));
		CsrfState session = login();

		revoke(session, grant.getGrantRef()).andExpect(status().isNoContent());

		LocalDateTime firstRevokedAt = reload(grant).getRevokedAt();

		revoke(session, grant.getGrantRef()).andExpect(status().isNoContent());

		assertThat(reload(grant).getRevokedAt()).isEqualTo(firstRevokedAt);
		assertThat(grants.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("만료된 동의도 철회할 수 있다")
	void revokesExpiredGrant() throws Exception {
		AccountAccessGrant grant = grants.saveAndFlush(newGrant(customer, link, account, nowUtc().minusDays(1)));

		revoke(login(), grant.getGrantRef()).andExpect(status().isNoContent());

		assertThat(reload(grant).getRevokedAt()).isNotNull();
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("다른 고객의 동의와 존재하지 않는 동의는 모두 404이다")
	void rejectsUnownedOrMissingGrant(boolean existing) throws Exception {
		BankCustomer other = saveCustomer("otheruser");
		BankAccount otherAccount = saveAccount(other, "1002987654321");
		ExternalMemberLink otherLink = saveLink(other, "43");

		AccountAccessGrant otherGrant = grants.saveAndFlush(newGrant(other, otherLink, otherAccount, null));

		String requestedRef = existing ? otherGrant.getGrantRef() : UUID.randomUUID().toString();

		revoke(login(), requestedRef).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		assertThat(reload(otherGrant).getRevokedAt()).isNull();
		assertThat(grants.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("미로그인 철회 요청은 CSRF 유무와 관계없이 401이다")
	void rejectsAnonymousRevocation() throws Exception {
		AccountAccessGrant grant = grants.saveAndFlush(newGrant(customer, link, account, null));

		mvc.perform(delete(API + "/{grantRef}", grant.getGrantRef())).andExpect(status().isUnauthorized());

		revoke(csrf(null), grant.getGrantRef()).andExpect(status().isUnauthorized());

		assertThat(reload(grant).getRevokedAt()).isNull();
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("로그인 상태에서 CSRF 누락·불일치 철회 요청은 403이다")
	void rejectsMissingOrInvalidCsrf(boolean invalidToken) throws Exception {
		AccountAccessGrant grant = grants.saveAndFlush(newGrant(customer, link, account, null));
		CsrfState session = login();

		MockHttpServletRequestBuilder request = delete(API + "/{grantRef}", grant.getGrantRef()).session(
			session.session());

		if (invalidToken) {
			request.header(session.headerName(), "invalid-token");
		}

		mvc.perform(request).andExpect(status().isForbidden());

		assertThat(reload(grant).getRevokedAt()).isNull();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("로그인 이후 정지·해지된 고객도 본인 동의를 철회할 수 있다")
	void allowsUnavailableCustomerRevocation(CustomerStatus status) throws Exception {

		AccountAccessGrant grant = grants.saveAndFlush(newGrant(customer, link, account, null));
		CsrfState session = login();

		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		revoke(session, grant.getGrantRef()).andExpect(status().isNoContent());

		assertThat(reload(grant).getRevokedAt()).isNotNull();
	}

	@Test
	@DisplayName("회원 연결이 철회되고 계좌가 폐쇄되어도 기존 동의를 철회할 수 있다")
	void revokesGrantAfterLinkAndAccountBecomeUnavailable() throws Exception {
		AccountAccessGrant grant = grants.saveAndFlush(newGrant(customer, link, account, null));
		CsrfState session = login();

		link.revoke(nowUtc());
		links.saveAndFlush(link);

		ReflectionTestUtils.setField(account, "status", AccountStatus.CLOSED);
		ReflectionTestUtils.setField(account, "closedAt", nowUtc());
		accounts.saveAndFlush(account);

		revoke(session, grant.getGrantRef()).andExpect(status().isNoContent());

		assertThat(reload(grant).getRevokedAt()).isNotNull();
	}

	@Test
	@DisplayName("로그아웃 후 목록 조회와 이전 CSRF 토큰을 사용한 철회는 401이다")
	void rejectsRequestsAfterLogout() throws Exception {
		AccountAccessGrant grant = grants.saveAndFlush(newGrant(customer, link, account, null));
		CsrfState session = login();

		mvc.perform(post("/api/auth/logout").session(session.session()).header(session.headerName(), session.token()))
			.andExpect(status().isNoContent());

		assertThat(session.session().isInvalid()).isTrue();

		mvc.perform(get(API)).andExpect(status().isUnauthorized());

		mvc.perform(delete(API + "/{grantRef}", grant.getGrantRef()).header(session.headerName(), session.token()))
			.andExpect(status().isUnauthorized());

		assertThat(reload(grant).getRevokedAt()).isNull();
	}

	@Test
	@DisplayName("API로 철회한 뒤 같은 계좌와 목적의 새 동의를 생성할 수 있다")
	void createsNewGrantAfterRevocation() throws Exception {
		AccountAccessGrant previous = grants.saveAndFlush(newGrant(customer, link, account, null));
		CsrfState session = login();

		revoke(session, previous.getGrantRef()).andExpect(status().isNoContent());

		MvcResult result = mvc.perform(post(API).session(session.session())
			.header(session.headerName(), session.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "linkId": %d,
				  "accountRef": "%s",
				  "scope": "ACCOUNT_VERIFY",
				  "consentVersion": "v1",
				  "expiresAt": null
				}
				""".formatted(link.getId(), account.getAccountRef()))).andExpect(status().isCreated()).andReturn();

		String newGrantRef = JsonPath.read(result.getResponse().getContentAsString(), "$.grantRef");

		assertThat(newGrantRef).isNotEqualTo(previous.getGrantRef());
		assertThat(reload(previous).getRevokedAt()).isNotNull();
		assertThat(grants.count()).isEqualTo(2L);

		AccountAccessGrant current = grants.findByGrantRefAndCustomerId(newGrantRef, customer.getId()).orElseThrow();

		assertThat(current.getRevokedAt()).isNull();
		assertThat(current.isUsableAt(nowUtc())).isTrue();
	}

	private AccountAccessGrant newGrant(BankCustomer owner, ExternalMemberLink memberLink, BankAccount bankAccount,
		LocalDateTime expiresAt) {
		return new AccountAccessGrant(memberLink.getId(), owner.getId(), memberLink.getServiceCode(),
			bankAccount.getId(), Scope.ACCOUNT_VERIFY, "v1", nowUtc().minusDays(2), expiresAt);
	}

	private AccountAccessGrant reload(AccountAccessGrant grant) {
		return grants.findById(grant.getId()).orElseThrow();
	}

	private BankCustomer saveCustomer(String loginId) {
		BankCustomer saved = new BankCustomer(loginId, encoder.encode(PASSWORD), "동의 테스트 고객", "01012345678",
			NationalityType.DOMESTIC, nowUtc().minusDays(3));

		return customers.saveAndFlush(saved);
	}

	private BankAccount saveAccount(BankCustomer owner, String number) {
		BankAccount saved = BankAccount.openCustomerAccount(owner.getId(), "020", accountCrypto.encrypt("020", number),
			accountCrypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(3));

		return accounts.saveAndFlush(saved);
	}

	private ExternalMemberLink saveLink(BankCustomer owner, String externalMemberId) {
		return links.saveAndFlush(
			new ExternalMemberLink(owner.getId(), ServiceCode.FARM, externalMemberId, nowUtc().minusDays(3)));
	}

	private ResultActions revoke(CsrfState session, String grantRef) throws Exception {

		return mvc.perform(delete(API + "/{grantRef}", grantRef).session(session.session())
			.header(session.headerName(), session.token()));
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

		MockHttpSession csrfSession = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		return new CsrfState(csrfSession, JsonPath.read(response, "$.headerName"), JsonPath.read(response, "$.token"));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private OffsetDateTime toKst(LocalDateTime utc) {
		return utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9));
	}

	private record CsrfState(MockHttpSession session, String headerName, String token) {

		@Override
		public String toString() {
			return "CsrfState[REDACTED]";
		}
	}
}
