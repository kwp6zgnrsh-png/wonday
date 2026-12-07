package com.wonday.wonbankapi.accountgrant;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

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
import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Tag("integration")
@DisplayName("보험 서버 계좌 동의 검증 API MySQL 통합 테스트")
class AccountGrantVerificationIntegrationTest {

	private static final String API = "/api/internal/account-grants/verify";

	private static final String INSURANCE_TOKEN = "insurance-grant-verification-test-token";

	private static final String FARM_TOKEN = "farm-grant-verification-test-token";

	private static final String MEMBER_ID = "65";

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_grant_verification_test");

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
		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);
		properties.add("wonbank.member-link.farm-service-token", () -> FARM_TOKEN);
		properties.add("wonbank.outbox.enabled", () -> false);
		properties.add("wonbank.notification.sse.heartbeat-enabled", () -> false);
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private ExternalMemberLinkRepository links;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private AccountAccessGrantRepository grants;

	@Autowired
	private AccountNumberCrypto accountCrypto;

	@Autowired
	private Clock clock;

	private BankCustomer customer;
	private ExternalMemberLink link;
	private BankAccount account;

	@BeforeEach
	void setUp() {
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		customer = customers.saveAndFlush(
			new BankCustomer("verifyuser", "unused-password-hash", "계좌 동의 검증 고객", "01012345678",
				NationalityType.DOMESTIC, nowUtc().minusDays(2)));

		link = links.saveAndFlush(
			new ExternalMemberLink(customer.getId(), ServiceCode.INSURANCE, MEMBER_ID, nowUtc().minusDays(2)));

		account = saveAccount(customer, "1002123456789");
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"PREMIUM_PAYMENT", "PAYOUT_RECEIVE"})
	@DisplayName("보험 토큰은 세션과 CSRF 없이 용도별 동의를 검증한다")
	void verifiesGrantWithoutSessionOrCsrf(Scope scope) throws Exception {
		AccountAccessGrant grant = saveGrant(scope, null);

		MvcResult result = call(body(MEMBER_ID, account.getAccountRef(), grant.getGrantRef(), scope)).andExpect(
				status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(jsonPath("$.linkId").value(link.getId()))
			.andExpect(jsonPath("$.externalMemberId").value(MEMBER_ID))
			.andExpect(jsonPath("$.customerRef").value(customer.getCustomerRef()))
			.andExpect(jsonPath("$.accountRef").value(account.getAccountRef()))
			.andExpect(jsonPath("$.grantRef").value(grant.getGrantRef()))
			.andExpect(jsonPath("$.scope").value(scope.name()))
			.andExpect(jsonPath("$.consentVersion").value("v1"))
			.andExpect(jsonPath("$.expiresAt").value(org.hamcrest.Matchers.nullValue()))
			.andReturn();

		String checkedAt = JsonPath.read(result.getResponse().getContentAsString(), "$.checkedAt");

		assertThat(OffsetDateTime.parse(checkedAt).getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(result.getRequest().getSession(false)).isNull();
		assertThat(grants.count()).isEqualTo(1);
		assertThat(links.count()).isEqualTo(1);
		assertThat(accounts.count()).isEqualTo(1);
		assertThat(accounts.findById(account.getId()).orElseThrow().getBalance()).isZero();
	}

	@Test
	@DisplayName("만료 시각을 GMT+9로 반환하며 같은 요청을 반복해도 동의를 추가하지 않는다")
	void returnsExpirationAndAllowsRepeatedVerification() throws Exception {
		LocalDateTime expiresAtUtc = nowUtc().plusDays(1);
		AccountAccessGrant grant = saveGrant(Scope.PREMIUM_PAYMENT, expiresAtUtc);

		String request = body(MEMBER_ID, account.getAccountRef(), grant.getGrantRef(), Scope.PREMIUM_PAYMENT);

		for (int attempt = 0; attempt < 2; attempt++) {
			MvcResult result = call(request).andExpect(status().isOk()).andReturn();

			String expiresAt = JsonPath.read(result.getResponse().getContentAsString(), "$.expiresAt");

			assertThat(OffsetDateTime.parse(expiresAt)).isEqualTo(
				expiresAtUtc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
		}

		assertThat(grants.count()).isEqualTo(1);
	}

	@Test
	@DisplayName("농업 토큰도 검증 API에 접근하며 잘못된 본문은 400으로 거절한다")
	void farmTokenReachesRequestValidation() throws Exception {
		mvc.perform(post(API).header(HttpHeaders.AUTHORIZATION, "Bearer " + FARM_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"SALARY_PAYMENT", "SALARY_RECEIVE"})
	@DisplayName("농업 토큰은 같은 외부 회원 ID의 보험 연결과 구분해 급여 동의를 검증한다")
	void verifiesFarmSalaryGrant(Scope scope) throws Exception {
		ExternalMemberLink farmLink = saveFarmLink();
		AccountAccessGrant farmGrant = saveFarmGrant(farmLink, scope);

		MvcResult result = mvc.perform(post(API).header(HttpHeaders.AUTHORIZATION, "Bearer " + FARM_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.accept(MediaType.APPLICATION_JSON)
				.content(body(MEMBER_ID, account.getAccountRef(), farmGrant.getGrantRef(), scope)))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(jsonPath("$.linkId").value(farmLink.getId()))
			.andExpect(jsonPath("$.externalMemberId").value(MEMBER_ID))
			.andExpect(jsonPath("$.accountRef").value(account.getAccountRef()))
			.andExpect(jsonPath("$.grantRef").value(farmGrant.getGrantRef()))
			.andExpect(jsonPath("$.scope").value(scope.name()))
			.andExpect(jsonPath("$.consentVersion").value("v1"))
			.andReturn();

		// 기존 보험 연결과 농업 연결은 서로 다른 행이다.
		assertThat(farmLink.getId()).isNotEqualTo(link.getId());

		String checkedAt = JsonPath.read(result.getResponse().getContentAsString(), "$.checkedAt");

		assertThat(OffsetDateTime.parse(checkedAt).getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(result.getRequest().getSession(false)).isNull();
		assertThat(grants.count()).isEqualTo(1L);

		assertThat(accounts.findById(account.getId()).orElseThrow().getBalance()).isZero();
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"PREMIUM_PAYMENT", "PAYOUT_RECEIVE"})
	@DisplayName("농업 토큰으로 보험 목적을 검증하면 400으로 거절한다")
	void rejectsInsuranceScopeWithFarmToken(Scope scope) throws Exception {
		AccountAccessGrant insuranceGrant = saveGrant(scope, null);

		mvc.perform(post(API).header(HttpHeaders.AUTHORIZATION, "Bearer " + FARM_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body(MEMBER_ID, account.getAccountRef(), insuranceGrant.getGrantRef(), scope)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = {"SALARY_PAYMENT", "SALARY_RECEIVE"})
	@DisplayName("보험 토큰으로 급여 목적을 검증하면 400으로 거절한다")
	void rejectsSalaryScopeWithInsuranceToken(Scope scope) throws Exception {
		ExternalMemberLink farmLink = saveFarmLink();
		AccountAccessGrant farmGrant = saveFarmGrant(farmLink, scope);

		call(body(MEMBER_ID, account.getAccountRef(), farmGrant.getGrantRef(), scope)).andExpect(
			status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	@DisplayName("같은 고객과 회원 ID라도 농업 토큰으로 보험 동의를 사용할 수 없다")
	void rejectsInsuranceGrantWithFarmToken() throws Exception {
		saveFarmLink();

		AccountAccessGrant insuranceGrant = saveGrant(Scope.PREMIUM_PAYMENT, null);

		// 목적만 농업용으로 바꾸고 보험 동의 참조값을 보내도 거절해야 한다.
		mvc.perform(post(API).header(HttpHeaders.AUTHORIZATION, "Bearer " + FARM_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body(MEMBER_ID, account.getAccountRef(), insuranceGrant.getGrantRef(), Scope.SALARY_PAYMENT)))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCOUNT_GRANT_NOT_AUTHORIZED"));

		assertThat(grants.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("같은 고객과 회원 ID라도 보험 토큰으로 농업 동의를 사용할 수 없다")
	void rejectsFarmGrantWithInsuranceToken() throws Exception {
		ExternalMemberLink farmLink = saveFarmLink();

		AccountAccessGrant farmGrant = saveFarmGrant(farmLink, Scope.SALARY_RECEIVE);

		expectNotAuthorized(body(MEMBER_ID, account.getAccountRef(), farmGrant.getGrantRef(), Scope.PAYOUT_RECEIVE));

		assertThat(grants.count()).isEqualTo(1L);
	}

	private ExternalMemberLink saveFarmLink() {
		return links.saveAndFlush(
			new ExternalMemberLink(customer.getId(), ServiceCode.FARM, MEMBER_ID, nowUtc().minusDays(2)));
	}

	private AccountAccessGrant saveFarmGrant(ExternalMemberLink farmLink, Scope scope) {
		return grants.saveAndFlush(
			new AccountAccessGrant(farmLink.getId(), customer.getId(), ServiceCode.FARM, account.getId(), scope, "v1",
				nowUtc().minusDays(1), null));
	}

	@Test
	@DisplayName("서버 토큰이 누락되면 401을 반환한다")
	void rejectsMissingToken() throws Exception {
		mvc.perform(post(API).contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));
	}

	@Test
	@DisplayName("잘못된 서버 토큰은 401을 반환한다")
	void rejectsInvalidToken() throws Exception {
		mvc.perform(post(API).header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"member", "account", "grant", "scope"})
	@DisplayName("회원·계좌·동의·용도가 일치하지 않으면 같은 403을 반환한다")
	void rejectsMismatchedResources(String target) throws Exception {
		AccountAccessGrant grant = saveGrant(Scope.PREMIUM_PAYMENT, null);

		String memberId = target.equals("member") ? "66" : MEMBER_ID;
		String accountRef = target.equals("account") ? UUID.randomUUID().toString() : account.getAccountRef();
		String grantRef = target.equals("grant") ? UUID.randomUUID().toString() : grant.getGrantRef();
		Scope scope = target.equals("scope") ? Scope.PAYOUT_RECEIVE : Scope.PREMIUM_PAYMENT;

		expectNotAuthorized(body(memberId, accountRef, grantRef, scope));
	}

	@Test
	@DisplayName("다른 고객의 실제 계좌와 동의로 바꿔도 거절한다")
	void rejectsOtherCustomersGrant() throws Exception {
		BankCustomer other = customers.saveAndFlush(
			new BankCustomer("otheruser", "unused-password-hash", "다른 고객", "01098765432", NationalityType.DOMESTIC,
				nowUtc().minusDays(2)));

		ExternalMemberLink otherLink = links.saveAndFlush(
			new ExternalMemberLink(other.getId(), ServiceCode.INSURANCE, "66", nowUtc().minusDays(2)));

		BankAccount otherAccount = saveAccount(other, "1002987654321");

		AccountAccessGrant otherGrant = grants.saveAndFlush(
			new AccountAccessGrant(otherLink.getId(), other.getId(), ServiceCode.INSURANCE, otherAccount.getId(),
				Scope.PREMIUM_PAYMENT, "v1", nowUtc().minusDays(1), null));

		expectNotAuthorized(
			body(MEMBER_ID, otherAccount.getAccountRef(), otherGrant.getGrantRef(), Scope.PREMIUM_PAYMENT));
	}

	@ParameterizedTest
	@ValueSource(strings = {"customer", "account", "link", "grant", "expired"})
	@DisplayName("고객·계좌 정지와 연결·동의 철회 및 만료를 거절한다")
	void rejectsUnavailableResources(String target) throws Exception {
		AccountAccessGrant grant = saveGrant(Scope.PREMIUM_PAYMENT,
			target.equals("expired") ? nowUtc().minusHours(1) : null);

		switch (target) {
			case "customer" -> {
				ReflectionTestUtils.setField(customer, "status", CustomerStatus.SUSPENDED);
				customers.saveAndFlush(customer);
			}
			case "account" -> {
				ReflectionTestUtils.setField(account, "status", AccountStatus.SUSPENDED);
				accounts.saveAndFlush(account);
			}
			case "link" -> {
				link.revoke(nowUtc());
				links.saveAndFlush(link);
			}
			case "grant" -> {
				grant.revoke(nowUtc());
				grants.saveAndFlush(grant);
			}
			case "expired" -> {
				// 이미 만료된 동의로 생성했다.
			}
			default -> throw new IllegalArgumentException(target);
		}

		expectNotAuthorized(body(MEMBER_ID, account.getAccountRef(), grant.getGrantRef(), Scope.PREMIUM_PAYMENT));
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{", """
		{
		  "externalMemberId": "6 5",
		  "accountRef": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
		  "grantRef": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
		  "scope": "PREMIUM_PAYMENT"
		}
		""", """
		{
		  "externalMemberId": "9223372036854775808",
		  "accountRef": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
		  "grantRef": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
		  "scope": "PREMIUM_PAYMENT"
		}
		""", """
		{
		  "externalMemberId": "65",
		  "accountRef": "invalid",
		  "grantRef": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
		  "scope": "PREMIUM_PAYMENT"
		}
		""", """
		{
		  "externalMemberId": "65",
		  "accountRef": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
		  "grantRef": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
		  "scope": "ACCOUNT_VERIFY"
		}
		"""})
	@DisplayName("잘못된 요청은 400이며 동의를 생성하지 않는다")
	void rejectsInvalidRequests(String request) throws Exception {
		call(request).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

		assertThat(grants.count()).isZero();
	}

	@Test
	@DisplayName("지원하지 않는 요청 Content-Type은 415를 반환한다")
	void rejectsUnsupportedContentType() throws Exception {
		mvc.perform(post(API).header(HttpHeaders.AUTHORIZATION, "Bearer " + INSURANCE_TOKEN)
				.contentType(MediaType.TEXT_PLAIN)
				.content("{}"))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
	}

	@Test
	@DisplayName("지원하지 않는 Accept 헤더는 406을 반환한다")
	void rejectsUnsupportedAccept() throws Exception {
		AccountAccessGrant grant = saveGrant(Scope.PREMIUM_PAYMENT, null);

		mvc.perform(post(API).header(HttpHeaders.AUTHORIZATION, "Bearer " + INSURANCE_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.accept(MediaType.APPLICATION_XML)
				.content(body(MEMBER_ID, account.getAccountRef(), grant.getGrantRef(), Scope.PREMIUM_PAYMENT)))
			.andExpect(status().isNotAcceptable())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
	}

	private ResultActions call(String request) throws Exception {
		return mvc.perform(post(API).header(HttpHeaders.AUTHORIZATION, "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(request));
	}

	private void expectNotAuthorized(String request) throws Exception {
		call(request).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCOUNT_GRANT_NOT_AUTHORIZED"))
			.andExpect(jsonPath("$.message").value("사용 가능한 계좌 동의를 확인할 수 없습니다."))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
	}

	private String body(String memberId, String accountRef, String grantRef, Scope scope) {
		return """
			{
			  "externalMemberId": "%s",
			  "accountRef": "%s",
			  "grantRef": "%s",
			  "scope": "%s"
			}
			""".formatted(memberId, accountRef, grantRef, scope.name());
	}

	private AccountAccessGrant saveGrant(Scope scope, LocalDateTime expiresAt) {
		return grants.saveAndFlush(
			new AccountAccessGrant(link.getId(), customer.getId(), ServiceCode.INSURANCE, account.getId(), scope, "v1",
				nowUtc().minusDays(1), expiresAt));
	}

	private BankAccount saveAccount(BankCustomer owner, String number) {
		return accounts.saveAndFlush(
			BankAccount.openCustomerAccount(owner.getId(), "020", accountCrypto.encrypt("020", number),
				accountCrypto.fingerprint("020", number), number.substring(number.length() - 4),
				nowUtc().minusDays(2)));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}