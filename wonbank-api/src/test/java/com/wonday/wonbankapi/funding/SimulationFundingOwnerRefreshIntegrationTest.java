package com.wonday.wonbankapi.funding;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.funding.dto.SimulationFundingRequest;
import com.wonday.wonbankapi.funding.service.SimulationFundingProcessor;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("본인 계좌 충전 시 고객 상태 갱신 통합 테스트")
class SimulationFundingOwnerRefreshIntegrationTest {

	private static final String URL = "/api/admin/simulation-fundings";
	private static final String ADMIN_LOGIN = "self-admin";
	private static final String PASSWORD = "TestPassword123!";
	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";
	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_funding_owner_refresh_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		// 최초 관리자 조회의 엔티티가 요청 중 유지되는 조건을 명시한다.
		properties.add("spring.jpa.open-in-view", () -> true);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
		properties.add("wonbank.account.bank-code", () -> "020");

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> "");
		properties.add("wonbank.insurer.operating-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");

		properties.add("wonbank.outbox.enabled", () -> false);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private OutboxEventRepository events;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@PersistenceContext
	private EntityManager entityManager;

	@MockitoSpyBean
	private SimulationFundingProcessor processor;

	private Long administratorId;
	private Long accountId;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer administrator = new BankCustomer(ADMIN_LOGIN, passwordEncoder.encode(PASSWORD), "본인 충전 관리자",
			"01012345678", NationalityType.DOMESTIC, TestFixtures.nowUtc());

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);

		administratorId = customers.saveAndFlush(administrator).getId();

		String number = "1002123456789";

		BankAccount account = BankAccount.openCustomerAccount(administratorId, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), "6789", TestFixtures.nowUtc());

		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);

		accountId = accounts.saveAndFlush(account).getId();
	}

	@Test
	@DisplayName("활성 관리자는 본인 계좌를 충전하고 완료 이벤트를 함께 저장한다")
	void activeAdministratorCanFundOwnAccount() throws Exception {
		AuthState auth = login();

		mockMvc.perform(fund(auth))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accountRef").value(ACCOUNT_REF))
			.andExpect(jsonPath("$.amount").value(10000));

		assertState(10_000L, 1L);

		assertThat(customers.findById(administratorId).orElseThrow().getStatus()).isEqualTo(CustomerStatus.ACTIVE);
	}

	@Test
	@DisplayName("관리자 확인 직후 정지가 커밋되면 충전을 거절하고 금융 기록과 이벤트를 남기지 않는다")
	void rejectsOwnFundingWhenOwnerIsSuspendedAfterAdministratorCheck() throws Exception {

		AuthState auth = login();

		// 설정은 트랜잭션 프록시 내부의 실제 spy에 적용한다.
		SimulationFundingProcessor processorSpy = AopTestUtils.getUltimateTargetObject(processor);

		assertThat(mockingDetails(processorSpy).isSpy()).isTrue();

		doAnswer(invocation -> {
			// 관리자 확인과 충전 트랜잭션 시작이 완료된 시점이다.
			BankCustomer cachedAdministrator = entityManager.find(BankCustomer.class, administratorId);

			assertThat(cachedAdministrator).isNotNull();
			assertThat(entityManager.contains(cachedAdministrator)).isTrue();
			assertThat(cachedAdministrator.getStatus()).isEqualTo(CustomerStatus.ACTIVE);

			suspendAdministratorInAnotherTransaction();

			CustomerStatus databaseStatus = entityManager.createQuery("""
				select customer.status
				from BankCustomer customer
				where customer.id = :customerId
				""", CustomerStatus.class).setParameter("customerId", administratorId).getSingleResult();

			assertThat(databaseStatus).isEqualTo(CustomerStatus.SUSPENDED);

			// DB는 정지됐지만 관리 중인 엔티티에는 이전 값이 남아 있다.
			assertThat(cachedAdministrator.getStatus()).isEqualTo(CustomerStatus.ACTIVE);

			return invocation.callRealMethod();
		}).when(processorSpy).process(any(SimulationFundingRequest.class));

		// 실제 요청은 기존 Spring 트랜잭션 프록시를 거친다.
		mockMvc.perform(fund(auth))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("MOCK_FUNDING_UNAVAILABLE"));

		verify(processorSpy).process(any(SimulationFundingRequest.class));

		assertState(0L, 0L);

		// 별도 트랜잭션에서 커밋한 고객 정지 상태는 유지된다.
		assertThat(customers.findById(administratorId).orElseThrow().getStatus()).isEqualTo(CustomerStatus.SUSPENDED);
	}

	private void suspendAdministratorInAnotherTransaction() throws Exception {
		ExecutorService executor = Executors.newSingleThreadExecutor();

		try {
			Future<Integer> committed = executor.submit(() -> {
				TransactionTemplate transaction = new TransactionTemplate(transactionManager);

				transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

				return Objects.requireNonNull(transaction.execute(transactionStatus -> entityManager.createQuery("""
						update BankCustomer customer
						set customer.status = :status
						where customer.id = :customerId
						""")
					.setParameter("status", CustomerStatus.SUSPENDED)
					.setParameter("customerId", administratorId)
					.executeUpdate()));
			});

			// execute()가 반환된 뒤이므로 실제 커밋까지 완료됐다.
			assertThat(committed.get(15, TimeUnit.SECONDS)).isEqualTo(1);
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private void assertState(long expectedBalance, long expectedCount) {
		assertThat(accounts.findById(accountId).orElseThrow().getBalance()).isEqualTo(expectedBalance);

		assertThat(transactions.count()).isEqualTo(expectedCount);
		assertThat(entries.count()).isEqualTo(expectedCount);
		assertThat(requests.count()).isEqualTo(expectedCount);
		assertThat(events.count()).isEqualTo(expectedCount);

		for (BankTransaction transaction : transactions.findAll()) {
			OutboxEvent event = events.findByTransactionIdAndEventType(transaction.getId(),
				OutboxEvent.TRANSACTION_SUCCEEDED).orElseThrow();

			assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
			assertThat(event.getAttemptCount()).isZero();
		}
	}

	private MockHttpServletRequestBuilder fund(AuthState auth) {
		return post(URL).session(auth.session())
			.header(auth.headerName(), auth.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "fundingRef": "%s",
				  "accountRef": "%s",
				  "amount": 10000
				}
				""".formatted(FUNDING_REF, ACCOUNT_REF));
	}

	private AuthState login() throws Exception {
		AuthState beforeLogin = csrf(null);

		MvcResult result = mockMvc.perform(post("/api/auth/login").session(beforeLogin.session())
			.header(beforeLogin.headerName(), beforeLogin.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "loginId": "%s",
				  "password": "%s"
				}
				""".formatted(ADMIN_LOGIN, PASSWORD))).andExpect(status().isNoContent()).andReturn();

		MockHttpSession session = Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));

		return csrf(session);
	}

	private AuthState csrf(MockHttpSession session) throws Exception {
		MockHttpServletRequestBuilder request = get("/api/auth/csrf");

		if (session != null) {
			request.session(session);
		}

		MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();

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