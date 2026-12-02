package com.wonday.wonbankapi.memberlink;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.dto.MemberLinkRequest;
import com.wonday.wonbankapi.memberlink.dto.MemberLinkResponse;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.service.MemberLinkService;
import com.wonday.wonbankapi.support.TestFixtures;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("보험 회원 연결과 농업 직접 연결 차단 API")
class MemberLinkIntegrationTest {

	private static final String API = "/api/internal/member-links";

	private static final String FARM_TOKEN = "farm-member-link-test-token-00000001";
	private static final String INSURANCE_TOKEN = "insurance-member-link-test-token-0001";

	private static final String NAME = "연결 테스트 고객";
	private static final String PHONE = "01012345678";
	private static final String PASSWORD = "TestPassword123!";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_member_link_test");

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

		properties.add("wonbank.member-link.farm-service-token", () -> FARM_TOKEN);
		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private CustomerIdentityCrypto crypto;

	@Autowired
	private PasswordEncoder encoder;

	@Autowired
	private Clock clock;

	@Autowired
	private MemberLinkService service;

	@MockitoSpyBean
	private ExternalMemberLinkRepository links;

	private BankCustomer customer;

	@BeforeEach
	void setUp() {
		links.deleteAll();
		customers.deleteAll();

		customer = saveCustomer("linkuser", NationalityType.DOMESTIC, TestFixtures.IDENTITY_NUMBER);
	}

	@Test
	@DisplayName("보험 서버 토큰으로 세션과 CSRF 없이 일치 고객을 연결한다")
	void linksInsuranceCustomer() throws Exception {
		MvcResult result = insuranceRequest(body()).andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.linkId").isNumber())
			.andExpect(jsonPath("$.customerRef").value(customer.getCustomerRef()))
			.andExpect(jsonPath("$.serviceCode").value("INSURANCE"))
			.andExpect(jsonPath("$.externalMemberId").value("42"))
			.andExpect(jsonPath("$.identityNumber").doesNotExist())
			.andExpect(jsonPath("$.identityHmac").doesNotExist())
			.andExpect(jsonPath("$.phone").doesNotExist())
			.andExpect(jsonPath("$.name").doesNotExist())
			.andReturn();

		assertThat(result.getRequest().getSession(false)).isNull();

		ExternalMemberLink saved = links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE,
			"42").orElseThrow();

		assertThat(saved.getCustomerId()).isEqualTo(customer.getId());
		assertThat(links.count()).isEqualTo(1L);

		mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("농업 직접 연결은 기존 연결 유무와 관계없이 1원 인증을 요구한다")
	void blocksFarmDirectLink(boolean alreadyLinked) throws Exception {
		if (alreadyLinked) {
			links.saveAndFlush(new ExternalMemberLink(customer.getId(), ServiceCode.FARM, "42", nowUtc()));
		}

		mvc.perform(post(API).header("Authorization", "Bearer " + FARM_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ONE_WON_VERIFICATION_REQUIRED"));

		assertThat(links.count()).isEqualTo(alreadyLinked ? 1L : 0L);
	}

	@Test
	@DisplayName("외국인 고객도 일치하는 외국인등록번호로 보험에 연결한다")
	void linksForeignCustomer() throws Exception {
		customers.deleteAll();

		customer = saveCustomer("foreignuser", NationalityType.FOREIGN, TestFixtures.IDENTITY_NUMBER);

		insuranceRequest(body().replace("DOMESTIC", "FOREIGN")).andExpect(status().isOk())
			.andExpect(jsonPath("$.customerRef").value(customer.getCustomerRef()));

		assertThat(links.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("토큰 누락과 중복 Authorization 헤더는 401이다")
	void rejectsMissingOrDuplicateAuthorization() throws Exception {
		mvc.perform(post(API).contentType(MediaType.APPLICATION_JSON).content(body()))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		mvc.perform(post(API).header("Authorization", "Bearer " + FARM_TOKEN, "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body())).andExpect(status().isUnauthorized());

		assertThat(links.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "Bearer invalid-token", "Basic abc", "Bearer"})
	@DisplayName("잘못된 서버 토큰과 인증 형식은 401이다")
	void rejectsInvalidAuthorization(String authorization) throws Exception {
		mvc.perform(
				post(API).header("Authorization", authorization).contentType(MediaType.APPLICATION_JSON).content(body()))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		assertThat(links.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"name", "nationality", "phone", "identity"})
	@DisplayName("보험 회원 정보가 하나라도 다르면 404이며 저장하지 않는다")
	void rejectsInformationMismatch(String field) throws Exception {
		String request = switch (field) {
			case "name" -> body().replace(NAME, "다른 고객");
			case "nationality" -> body().replace("DOMESTIC", "FOREIGN");
			case "phone" -> body().replace(PHONE, "01011112222");
			case "identity" -> body().replace("000000-0000000", "000000-0000001");
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		};

		insuranceRequest(request).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("CUSTOMER_MATCH_NOT_FOUND"));

		assertThat(links.count()).isZero();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객은 보험 연결을 거부한다")
	void rejectsInactiveCustomer(CustomerStatus status) throws Exception {
		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		assertUnavailableCustomer();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("개인 고객이 아니면 보험 연결을 거부한다")
	void rejectsNonIndividualCustomer(CustomerType type) throws Exception {
		ReflectionTestUtils.setField(customer, "customerType", type);
		customers.saveAndFlush(customer);

		assertUnavailableCustomer();
	}

	@Test
	@DisplayName("저장된 전화번호가 없는 고객은 보험에 자동 연결하지 않는다")
	void rejectsMissingStoredPhone() throws Exception {
		ReflectionTestUtils.setField(customer, "phone", null);
		customers.saveAndFlush(customer);

		insuranceRequest(body()).andExpect(status().isNotFound());

		assertThat(links.count()).isZero();
	}

	@Test
	@DisplayName("식별번호가 등록되지 않은 고객은 보험에 자동 연결하지 않는다")
	void rejectsLegacyCustomerWithoutIdentity() throws Exception {
		ReflectionTestUtils.setField(customer, "identityCiphertext", null);
		ReflectionTestUtils.setField(customer, "identityHmac", null);
		customers.saveAndFlush(customer);

		insuranceRequest(body()).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("CUSTOMER_MATCH_NOT_FOUND"));

		assertThat(links.count()).isZero();
	}

	@Test
	@DisplayName("보험의 동일 요청은 기존 연결 ID와 연결 시각을 유지한다")
	void reusesExistingInsuranceLink() throws Exception {
		long firstId = linkInsurance();
		ExternalMemberLink original = links.findById(firstId).orElseThrow();

		assertThat(linkInsurance()).isEqualTo(firstId);
		assertThat(links.findById(firstId).orElseThrow().getLinkedAt()).isEqualTo(original.getLinkedAt());
		assertThat(links.count()).isEqualTo(1L);

		insuranceRequest(body().replace(NAME, "다른 고객")).andExpect(status().isNotFound());

		assertThat(links.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("같은 외부 회원 ID의 농업 연결에 영향을 주지 않고 보험 연결을 생성한다")
	void separatesExternalIdsByService() throws Exception {
		ExternalMemberLink farmLink = links.saveAndFlush(
			new ExternalMemberLink(customer.getId(), ServiceCode.FARM, "42", nowUtc()));

		long insuranceId = linkInsurance();

		assertThat(insuranceId).isNotEqualTo(farmLink.getId());
		assertThat(links.count()).isEqualTo(2L);
		assertThat(links.findById(farmLink.getId()).orElseThrow().getServiceCode()).isEqualTo(ServiceCode.FARM);
	}

	@Test
	@DisplayName("다른 고객의 보험 연결을 덮어쓰지 않는다")
	void preservesExistingOwnerOnConflict() throws Exception {
		BankCustomer other = saveCustomer("otheruser", NationalityType.DOMESTIC, "0000000000001");

		ExternalMemberLink existing = links.saveAndFlush(
			new ExternalMemberLink(other.getId(), ServiceCode.INSURANCE, "42", nowUtc()));

		insuranceRequest(body()).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("EXTERNAL_MEMBER_ALREADY_LINKED"));

		assertThat(links.findById(existing.getId()).orElseThrow().getCustomerId()).isEqualTo(other.getId());
		assertThat(links.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("사전 조회가 놓친 보험 연결 중복도 DB 제약으로 거부하고 롤백한다")
	void translatesDatabaseConflict() throws Exception {
		long originalId = linkInsurance();

		doReturn(Optional.empty()).when(links)
			.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE, "42");

		insuranceRequest(body()).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("EXTERNAL_MEMBER_ALREADY_LINKED"));

		assertThat(links.count()).isEqualTo(1L);
		assertThat(links.findById(originalId)).isPresent();
	}

	@Test
	@DisplayName("동시 보험 연결 요청은 같은 ID를 반환하고 한 건만 저장한다")
	void serializesConcurrentInsuranceRequests() throws Exception {
		MemberLinkRequest request = new MemberLinkRequest("42", NAME, NationalityType.DOMESTIC, PHONE,
			TestFixtures.IDENTITY_NUMBER);

		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<MemberLinkResponse> first = executor.submit(() -> {
				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("테스트 시작 대기 초과");
				}
				return service.link(ServiceCode.INSURANCE, request);
			});

			Future<MemberLinkResponse> second = executor.submit(() -> {
				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("테스트 시작 대기 초과");
				}
				return service.link(ServiceCode.INSURANCE, request);
			});

			start.countDown();

			assertThat(first.get(30, TimeUnit.SECONDS).linkId()).isEqualTo(second.get(30, TimeUnit.SECONDS).linkId());
			assertThat(links.count()).isEqualTo(1L);
		} finally {
			start.countDown();
			executor.shutdownNow();

			assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
		}
	}

	@Test
	@DisplayName("고객 세션과 서버 토큰은 서로의 인증을 대신할 수 없다")
	void separatesCustomerAndServiceAuthentication() throws Exception {
		MvcResult csrfResult = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)csrfResult.getRequest().getSession(false));

		String csrfJson = csrfResult.getResponse().getContentAsString();
		String headerName = JsonPath.read(csrfJson, "$.headerName");
		String csrfToken = JsonPath.read(csrfJson, "$.token");

		MvcResult loginResult = mvc.perform(post("/api/auth/login").session(session)
			.header(headerName, csrfToken)
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{"loginId":"linkuser","password":"TestPassword123!"}
				""")).andExpect(status().isNoContent()).andReturn();

		MockHttpSession loggedInSession = Objects.requireNonNull(
			(MockHttpSession)loginResult.getRequest().getSession(false));

		mvc.perform(get("/api/auth/me").session(loggedInSession)).andExpect(status().isOk());

		mvc.perform(post(API).session(loggedInSession).contentType(MediaType.APPLICATION_JSON).content(body()))
			.andExpect(status().isUnauthorized());

		mvc.perform(get("/api/auth/me").session(loggedInSession)).andExpect(status().isOk());

		mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + INSURANCE_TOKEN))
			.andExpect(status().isUnauthorized());

		assertThat(links.count()).isZero();
	}

	@Test
	@DisplayName("유효한 서버 토큰도 허용되지 않은 경로와 메서드를 사용할 수 없다")
	void restrictsInternalRouteAndMethod() throws Exception {
		mvc.perform(get(API).header("Authorization", "Bearer " + INSURANCE_TOKEN)).andExpect(status().isForbidden());

		mvc.perform(post(API + "/other").header("Authorization", "Bearer " + INSURANCE_TOKEN))
			.andExpect(status().isForbidden());
	}

	@ParameterizedTest
	@MethodSource("invalidBodies")
	@DisplayName("잘못된 보험 연결 입력은 400이며 연결을 저장하지 않는다")
	void rejectsInvalidPayload(String requestBody) throws Exception {
		insuranceRequest(requestBody).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertThat(links.count()).isZero();
	}

	private void assertUnavailableCustomer() throws Exception {
		insuranceRequest(body()).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CUSTOMER_UNAVAILABLE"));

		assertThat(links.count()).isZero();
	}

	private ResultActions insuranceRequest(String requestBody) throws Exception {
		return mvc.perform(post(API).header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(requestBody));
	}

	private long linkInsurance() throws Exception {
		MvcResult result = insuranceRequest(body()).andExpect(status().isOk()).andReturn();

		Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.linkId");

		return id.longValue();
	}

	private BankCustomer saveCustomer(String loginId, NationalityType nationality, String identityNumber) {
		LocalDateTime now = nowUtc();

		BankCustomer saved = new BankCustomer(loginId, encoder.encode(PASSWORD), NAME, PHONE, nationality, now);

		saved.registerIdentity(crypto.encrypt(saved.getCustomerRef(), saved.getIdentityType(), identityNumber),
			crypto.fingerprint(saved.getIdentityType(), identityNumber), now);

		return customers.saveAndFlush(saved);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private static String body() {
		return """
			{
			  "externalMemberId": "42",
			  "name": "%s",
			  "nationalityType": "DOMESTIC",
			  "phone": "%s",
			  "identityNumber": "000000-0000000"
			}
			""".formatted(NAME, PHONE);
	}

	private static Stream<String> invalidBodies() {
		return Stream.of("{", body().replace("\"externalMemberId\": \"42\",", ""), body().replace("\"42\"", "\" \""),
			body().replace("\"42\"", "\"회원42\""), body().replace("\"42\"", "\"" + "x".repeat(101) + "\""),
			body().replace(NAME, " "), body().replace("\"DOMESTIC\"", "null"), body().replace(PHONE, "invalid-phone"),
			body().replace("000000-0000000", "123"));
	}
}