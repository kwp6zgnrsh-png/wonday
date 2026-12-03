package com.wonday.wonbankapi.accountverification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.UnsupportedEncodingException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
import com.wonday.wonbankapi.accountverification.dto.AccountVerificationResponse;
import com.wonday.wonbankapi.accountverification.entity.AccountVerification;
import com.wonday.wonbankapi.accountverification.entity.AccountVerification.Result;
import com.wonday.wonbankapi.accountverification.repository.AccountVerificationRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("외부 서비스 계좌 확인 API 통합 테스트")
class AccountVerificationIntegrationTest {

	private static final String API =
		"/api/internal/account-verifications";

	// 테스트 전용 서버 토큰이다.
	private static final String FARM_TOKEN =
		"test-only-farm-verification-token";
	private static final String INSURANCE_TOKEN =
		"test-only-insurance-verification-token";

	private static final String REQUEST_KEY =
		"6f846e21-b992-4b61-a14b-63013775f683";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
		.withDatabaseName("wonbank_verification_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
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
	private AccountAccessGrantRepository grants;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private AccountVerificationRepository verifications;

	@Autowired
	private AccountNumberCrypto accountCrypto;

	@Autowired
	private Clock clock;

	@MockitoSpyBean
	private ObjectMapper objectMapper;

	private BankCustomer customer;
	private BankAccount account;
	private ExternalMemberLink farmLink;
	private ExternalMemberLink insuranceLink;
	private AccountAccessGrant farmGrant;
	private AccountAccessGrant insuranceGrant;

	@BeforeEach
	void setUp() {
		verifications.deleteAll();
		requests.deleteAll();
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		customer = saveCustomer("verificationuser");
		account = saveAccount(customer, "1002123456789");

		// 외부 회원 ID가 같아도 서비스별로 서로 다른 연결이다.
		farmLink = saveLink(customer, ServiceCode.FARM, "42");
		insuranceLink = saveLink(customer, ServiceCode.INSURANCE, "42");

		farmGrant = saveGrant(customer, farmLink, account);
		insuranceGrant = saveGrant(customer, insuranceLink, account);
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("유효한 서버 토큰과 동의로 계좌를 확인하고 결과를 저장한다")
	void verifiesAccount(ServiceCode serviceCode) throws Exception {
		AccountAccessGrant grant = serviceCode == ServiceCode.FARM
			? farmGrant : insuranceGrant;

		MvcResult result = send(
			token(serviceCode),
			REQUEST_KEY,
			body("42", grant.getGrantRef(), account.getAccountRef()))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(
				MediaType.APPLICATION_JSON))
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.result").value("VERIFIED"))
			.andExpect(jsonPath("$.accountRef").value(account.getAccountRef()))
			.andExpect(jsonPath("$.bankCode").value("020"))
			.andReturn();

		assertThat(requests.count()).isEqualTo(1L);
		assertThat(verifications.count()).isEqualTo(1L);

		IdempotencyRequest savedRequest = requests.findAll().getFirst();
		AccountVerification verification =
			verifications.findAll().getFirst();

		assertThat(savedRequest.isCompleted()).isTrue();
		assertThat(savedRequest.getResponseStatus()).isEqualTo(200);
		assertThat(savedRequest.getClientService())
			.isEqualTo(ClientService.valueOf(serviceCode.name()));

		assertThat(verification.getRequestId())
			.isEqualTo(savedRequest.getId());
		assertThat(verification.getGrantId()).isEqualTo(grant.getId());
		assertThat(verification.getAccountId()).isEqualTo(account.getId());
		assertThat(verification.getResult()).isEqualTo(Result.VERIFIED);

		String json = result.getResponse().getContentAsString();
		String checkedAt = JsonPath.read(json, "$.checkedAt");

		assertThat(OffsetDateTime.parse(checkedAt).getOffset())
			.isEqualTo(ZoneOffset.ofHours(9));
		assertThat(OffsetDateTime.parse(checkedAt).toInstant())
			.isEqualTo(
				verification.getCheckedAt().toInstant(ZoneOffset.UTC));

		assertThat(objectMapper.readTree(savedRequest.getResponsePayload()))
			.isEqualTo(objectMapper.readTree(json));
	}

	@Test
	@DisplayName("같은 키와 같은 내용의 재시도는 기존 결과를 반환한다")
	void replaysSameRequest() throws Exception {
		String requestBody = farmBody();

		MvcResult first = send(FARM_TOKEN, REQUEST_KEY, requestBody)
			.andExpect(status().isOk())
			.andReturn();

		MvcResult second = send(FARM_TOKEN, REQUEST_KEY, requestBody)
			.andExpect(status().isOk())
			.andReturn();

		assertSameJson(first, second);
		assertThat(requests.count()).isEqualTo(1L);
		assertThat(verifications.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("UUID 대소문자만 다른 재시도는 동일 요청으로 처리한다")
	void replaysNormalizedReferences() throws Exception {
		MvcResult first = send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isOk())
			.andReturn();

		String uppercaseBody = body(
			"42",
			farmGrant.getGrantRef().toUpperCase(java.util.Locale.ROOT),
			account.getAccountRef().toUpperCase(java.util.Locale.ROOT));

		MvcResult second = send(FARM_TOKEN, REQUEST_KEY, uppercaseBody)
			.andExpect(status().isOk())
			.andReturn();

		assertSameJson(first, second);
		assertThat(requests.count()).isEqualTo(1L);
		assertThat(verifications.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("같은 키로 다른 내용을 보내면 409이며 기존 결과는 유지한다")
	void rejectsChangedRequestWithSameKey() throws Exception {
		send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isOk());

		String changed = body(
			"43", farmGrant.getGrantRef(), account.getAccountRef());

		send(FARM_TOKEN, REQUEST_KEY, changed)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

		assertThat(requests.count()).isEqualTo(1L);
		assertThat(verifications.count()).isEqualTo(1L);
		assertThat(verifications.findAll().getFirst().getResult())
			.isEqualTo(Result.VERIFIED);
	}

	@Test
	@DisplayName("농업과 보험은 같은 요청 키를 독립적으로 사용할 수 있다")
	void separatesIdempotencyByService() throws Exception {
		send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isOk());

		send(
			INSURANCE_TOKEN,
			REQUEST_KEY,
			body("42", insuranceGrant.getGrantRef(), account.getAccountRef()))
			.andExpect(status().isOk());

		assertThat(requests.count()).isEqualTo(2L);
		assertThat(verifications.count()).isEqualTo(2L);
		assertThat(requests.findAll())
			.extracting(IdempotencyRequest::getClientService)
			.containsExactlyInAnyOrder(
				ClientService.FARM, ClientService.INSURANCE);
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing", "invalid"})
	@DisplayName("서버 토큰이 없거나 잘못되면 401이며 처리 기록을 남기지 않는다")
	void rejectsInvalidServiceToken(String invalidCase) throws Exception {
		MockHttpServletRequestBuilder request = post(API)
			.header("Idempotency-Key", REQUEST_KEY)
			.contentType(MediaType.APPLICATION_JSON)
			.content(farmBody());

		if (invalidCase.equals("invalid")) {
			request.header("Authorization", "Bearer invalid-token");
		}

		mvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		assertNoProcessingRecords();
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"missing", "blank", "space", "long", "multiple"
	})
	@DisplayName("요청 키 누락·잘못된 형식·중복 헤더는 400이다")
	void rejectsInvalidRequestKey(String invalidCase) throws Exception {
		MockHttpServletRequestBuilder request = post(API)
			.header("Authorization", "Bearer " + FARM_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(farmBody());

		switch (invalidCase) {
			case "missing" -> {
			}
			case "blank" -> request.header("Idempotency-Key", "");
			case "space" -> request.header("Idempotency-Key", "request key");
			case "long" -> request.header(
				"Idempotency-Key", "k".repeat(101));
			case "multiple" -> request.header(
				"Idempotency-Key", REQUEST_KEY, "another-key");
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		mvc.perform(request)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertNoProcessingRecords();
	}

	@Test
	@DisplayName("잘못된 요청 본문은 400이며 처리 기록을 남기지 않는다")
	void rejectsInvalidBody() throws Exception {
		send(
			FARM_TOKEN,
			REQUEST_KEY,
			body("42", "invalid-uuid", account.getAccountRef()))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertNoProcessingRecords();
	}

	@Test
	@DisplayName("보험 토큰으로 농업 동의를 사용할 수 없다")
	void rejectsGrantFromAnotherService() throws Exception {
		send(INSURANCE_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.result").value("NOT_AUTHORIZED"));

		assertRejectedRecord(Result.NOT_AUTHORIZED, ClientService.INSURANCE);
	}

	@ParameterizedTest
	@ValueSource(strings = {"account", "grant"})
	@DisplayName("다른 고객의 계좌 또는 동의를 사용할 수 없다")
	void rejectsOtherCustomersResources(String resource) throws Exception {
		BankCustomer other = saveCustomer("otheruser");
		BankAccount otherAccount = saveAccount(other, "1002987654321");
		ExternalMemberLink otherLink =
			saveLink(other, ServiceCode.FARM, "43");
		AccountAccessGrant otherGrant =
			saveGrant(other, otherLink, otherAccount);

		String requestedAccount = resource.equals("account")
			? otherAccount.getAccountRef() : account.getAccountRef();
		String requestedGrant = resource.equals("grant")
			? otherGrant.getGrantRef() : farmGrant.getGrantRef();

		send(
			FARM_TOKEN,
			REQUEST_KEY,
			body("42", requestedGrant, requestedAccount))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.result").value("NOT_AUTHORIZED"));

		assertRejectedRecord(Result.NOT_AUTHORIZED, ClientService.FARM);
	}

	@ParameterizedTest
	@ValueSource(strings = {"revoked", "expired", "scope", "link"})
	@DisplayName("철회·만료·다른 목적의 동의와 철회된 회원 연결을 거부한다")
	void rejectsUnavailableAuthorization(String invalidCase)
		throws Exception {

		switch (invalidCase) {
			case "revoked" -> {
				farmGrant.revoke(nowUtc());
				grants.saveAndFlush(farmGrant);
			}
			case "expired" -> {
				ReflectionTestUtils.setField(
					farmGrant, "expiresAt", nowUtc().minusHours(1));
				grants.saveAndFlush(farmGrant);
			}
			case "scope" -> {
				ReflectionTestUtils.setField(
					farmGrant, "scope", Scope.BALANCE_READ);
				grants.saveAndFlush(farmGrant);
			}
			case "link" -> {
				farmLink.revoke(nowUtc());
				links.saveAndFlush(farmLink);
			}
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.result").value("NOT_AUTHORIZED"));

		assertRejectedRecord(Result.NOT_AUTHORIZED, ClientService.FARM);
	}

	@ParameterizedTest
	@EnumSource(
		value = AccountStatus.class,
		names = {"SUSPENDED", "CLOSED"}
	)
	@DisplayName("정지·폐쇄 계좌는 사용 불가 결과와 409를 반환한다")
	void rejectsInactiveAccount(AccountStatus status) throws Exception {
		ReflectionTestUtils.setField(account, "status", status);

		if (status == AccountStatus.CLOSED) {
			ReflectionTestUtils.setField(account, "closedAt", nowUtc());
		}

		accounts.saveAndFlush(account);

		send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.result").value("INACTIVE"));

		assertRejectedRecord(Result.INACTIVE, ClientService.FARM);
	}

	@ParameterizedTest
	@EnumSource(
		value = CustomerStatus.class,
		names = {"SUSPENDED", "CLOSED"}
	)
	@DisplayName("정지·해지 고객은 사용 불가 결과와 409를 반환한다")
	void rejectsInactiveCustomer(CustomerStatus status) throws Exception {
		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.result").value("INACTIVE"));

		assertRejectedRecord(Result.INACTIVE, ClientService.FARM);
	}

	@Test
	@DisplayName("동의 철회 후 기존 키는 과거 결과를 반환하고 새 키는 재검증한다")
	void distinguishesReplayFromNewVerification() throws Exception {
		MvcResult first = send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isOk())
			.andReturn();

		farmGrant.revoke(nowUtc());
		grants.saveAndFlush(farmGrant);

		MvcResult replay = send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isOk())
			.andReturn();

		assertSameJson(first, replay);

		send(FARM_TOKEN, "new-verification-key", farmBody())
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.result").value("NOT_AUTHORIZED"));

		assertThat(requests.count()).isEqualTo(2L);
		assertThat(verifications.count()).isEqualTo(2L);
	}

	@Test
	@DisplayName("응답 직렬화 실패 시 요청 기록과 확인 기록이 함께 롤백된다")
	void rollsBackBothRecordsOnSerializationFailure() throws Exception {
		doThrow(new IllegalStateException("테스트 직렬화 실패"))
			.when(objectMapper)
			.writeValueAsString(any(AccountVerificationResponse.class));

		send(FARM_TOKEN, REQUEST_KEY, farmBody())
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertNoProcessingRecords();
	}

	@Test
	@DisplayName("동시에 들어온 동일 요청은 같은 결과를 반환하고 한 건만 저장한다")
	void handlesConcurrentDuplicateRequests() throws Exception {
		String requestBody = farmBody();
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<MvcResult> first = executor.submit(() -> {
				ready.countDown();

				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("테스트 시작 대기 초과");
				}

				return send(FARM_TOKEN, REQUEST_KEY, requestBody).andReturn();
			});

			Future<MvcResult> second = executor.submit(() -> {
				ready.countDown();

				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("테스트 시작 대기 초과");
				}

				return send(FARM_TOKEN, REQUEST_KEY, requestBody).andReturn();
			});

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			MvcResult firstResult = first.get(30, TimeUnit.SECONDS);
			MvcResult secondResult = second.get(30, TimeUnit.SECONDS);

			assertThat(firstResult.getResponse().getStatus()).isEqualTo(200);
			assertThat(secondResult.getResponse().getStatus()).isEqualTo(200);
			assertSameJson(firstResult, secondResult);

			assertThat(requests.count()).isEqualTo(1L);
			assertThat(verifications.count()).isEqualTo(1L);
			assertThat(requests.findAll().getFirst().isCompleted()).isTrue();
		} finally {
			start.countDown();
			executor.shutdownNow();
			assertThat(executor.awaitTermination(5, TimeUnit.SECONDS))
				.isTrue();
		}
	}

	private void assertRejectedRecord(
		Result result,
		ClientService clientService
	) {
		assertThat(requests.count()).isEqualTo(1L);
		assertThat(verifications.count()).isEqualTo(1L);

		IdempotencyRequest savedRequest = requests.findAll().getFirst();
		AccountVerification verification =
			verifications.findAll().getFirst();

		assertThat(savedRequest.isCompleted()).isTrue();
		assertThat(verification.getRequestId()).isEqualTo(savedRequest.getId());
		assertThat(verification.getClientService()).isEqualTo(clientService);
		assertThat(verification.getResult()).isEqualTo(result);
		assertThat(verification.getGrantId()).isNull();
		assertThat(verification.getAccountId()).isNull();
		assertThat(verification.getBankCode()).isNull();
	}

	private void assertNoProcessingRecords() {
		assertThat(requests.count()).isZero();
		assertThat(verifications.count()).isZero();
	}

	private void assertSameJson(MvcResult first, MvcResult second) throws UnsupportedEncodingException {
		assertThat(objectMapper.readTree(
			first.getResponse().getContentAsString()))
			.isEqualTo(objectMapper.readTree(
				second.getResponse().getContentAsString()));
	}

	private ResultActions send(
		String token,
		String requestKey,
		String requestBody
	) throws Exception {
		return mvc.perform(post(API)
			.header("Authorization", "Bearer " + token)
			.header("Idempotency-Key", requestKey)
			.contentType(MediaType.APPLICATION_JSON)
			.content(requestBody));
	}

	private String farmBody() {
		return body(
			"42", farmGrant.getGrantRef(), account.getAccountRef());
	}

	private String body(
		String externalMemberId,
		String grantRef,
		String accountRef
	) {
		return """
			{
			  "externalMemberId": "%s",
			  "grantRef": "%s",
			  "accountRef": "%s"
			}
			""".formatted(externalMemberId, grantRef, accountRef);
	}

	private BankCustomer saveCustomer(String loginId) {
		return customers.saveAndFlush(new BankCustomer(
			loginId,
			"unused-test-password-hash",
			"계좌 확인 테스트 고객",
			"01012345678",
			NationalityType.DOMESTIC,
			nowUtc().minusDays(3)));
	}

	private BankAccount saveAccount(BankCustomer owner, String number) {
		return accounts.saveAndFlush(BankAccount.openCustomerAccount(
			owner.getId(),
			"020",
			accountCrypto.encrypt("020", number),
			accountCrypto.fingerprint("020", number),
			number.substring(number.length() - 4),
			nowUtc().minusDays(3)));
	}

	private ExternalMemberLink saveLink(
		BankCustomer owner,
		ServiceCode serviceCode,
		String externalMemberId
	) {
		return links.saveAndFlush(new ExternalMemberLink(
			owner.getId(),
			serviceCode,
			externalMemberId,
			nowUtc().minusDays(3)));
	}

	private AccountAccessGrant saveGrant(
		BankCustomer owner,
		ExternalMemberLink link,
		BankAccount bankAccount
	) {
		return grants.saveAndFlush(new AccountAccessGrant(
			link.getId(),
			owner.getId(),
			link.getServiceCode(),
			bankAccount.getId(),
			Scope.ACCOUNT_VERIFY,
			"v1",
			nowUtc().minusDays(2),
			nowUtc().plusDays(1)));
	}

	private String token(ServiceCode serviceCode) {
		return serviceCode == ServiceCode.FARM
			? FARM_TOKEN : INSURANCE_TOKEN;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC))
			.truncatedTo(ChronoUnit.MICROS);
	}
}
