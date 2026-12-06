package com.wonday.wonbankapi.premium;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResolutionResponse;
import com.wonday.wonbankapi.premium.entity.PremiumPaymentControl;
import com.wonday.wonbankapi.premium.repository.PremiumPaymentControlRepository;
import com.wonday.wonbankapi.premium.service.PremiumPaymentControlService;
import com.wonday.wonbankapi.premium.service.PremiumPaymentResolutionService;
import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Tag("integration")
@DisplayName("보험료 이전 출금 시도 정리 API MySQL 통합 테스트")
class PremiumPaymentResolutionIntegrationTest {

	private static final String PAYMENT_URL = "/api/internal/premium-payments";

	private static final String RESOLUTION_URL = "/api/internal/premium-payments/resolve";

	private static final String INSURANCE_TOKEN = "resolution-insurance-test-token";

	private static final String FARM_TOKEN = "resolution-farm-test-token";

	private static final String INSURER_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final TestDatabase MYSQL = TestDatabase.create("wonbank_premium_resolution_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
		properties.add("wonbank.account.bank-code", () -> "020");

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> "");

		properties.add("wonbank.insurer.operating-account-ref", () -> INSURER_REF);
		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);
		properties.add("wonbank.member-link.farm-service-token", () -> FARM_TOKEN);

		properties.add("wonbank.outbox.enabled", () -> false);
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private ExternalMemberLinkRepository links;

	@Autowired
	private AccountAccessGrantRepository grants;

	@Autowired
	private PremiumPaymentControlRepository controls;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private OutboxEventRepository events;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private Clock clock;

	@MockitoSpyBean
	private PremiumPaymentControlService controlService;

	@MockitoSpyBean
	private PremiumPaymentResolutionService resolutions;

	private Long customerId;
	private Long linkId;
	private Long sourceId;
	private Long newSourceId;
	private Long insurerId;
	private Long oldGrantId;
	private String oldGrantRef;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		controls.deleteAll();
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		LocalDateTime now = nowUtc();

		BankCustomer customer = customers.saveAndFlush(
			new BankCustomer("resolution01", passwordEncoder.encode("TestPassword123!"), "출금 시도 테스트 고객", "01012345678",
				NationalityType.DOMESTIC, now.minusDays(1)));

		customerId = customer.getId();

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("insurer01", passwordEncoder.encode("TestPassword123!"), "테스트 보험사",
				"0212345678", now.minusDays(1)));

		sourceId = createCustomerAccount("1002123456789").getId();
		newSourceId = createCustomerAccount("1002987654321").getId();

		String insurerNumber = "1005123456789";

		BankAccount insurerAccount = BankAccount.openInsurerOperatingAccount(insurer, "020",
			crypto.encrypt("020", insurerNumber), crypto.fingerprint("020", insurerNumber), "6789", now.minusDays(1));

		ReflectionTestUtils.setField(insurerAccount, "accountRef", INSURER_REF);

		insurerAccount.credit(500L);
		insurerId = accounts.saveAndFlush(insurerAccount).getId();

		ExternalMemberLink link = links.saveAndFlush(
			new ExternalMemberLink(customerId, ServiceCode.INSURANCE, "42", now.minusDays(1)));

		linkId = link.getId();

		AccountAccessGrant oldGrant = createGrant(sourceId);
		oldGrantId = oldGrant.getId();
		oldGrantRef = oldGrant.getGrantRef();
	}

	@Test
	@DisplayName("동의 철회로 거절된 회차는 이전 시도를 차단한 뒤 새 계좌와 동의로 한 번 납부한다")
	void paysWithNewAccountAfterBlockingRejectedAttempt() throws Exception {
		revokeOldGrant();

		mvc.perform(payment(oldGrantRef, "1")).andExpect(status().isForbidden());

		assertState(30_000L, 30_000L, 500L, 0L);

		// 거절된 금융거래 트랜잭션은 제어 행과 멱등성 기록도 롤백한다.
		assertThat(controls.count()).isZero();
		assertThat(requests.count()).isZero();

		mvc.perform(resolution(oldGrantRef, "1"))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.status").value("RETRY_ALLOWED"))
			.andExpect(jsonPath("$.attemptNumber").value(1))
			.andExpect(jsonPath("$.nextAttemptNumber").value(2));

		PremiumPaymentControl control = controls.findByContractIdAndInstallmentNumber(123L, 1L).orElseThrow();

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isNull();

		// 정리 이후 늦게 도착한 이전 요청은 출금할 수 없다.
		mvc.perform(payment(oldGrantRef, "1")).andExpect(status().isConflict());

		assertState(30_000L, 30_000L, 500L, 0L);

		AccountAccessGrant newGrant = createGrant(newSourceId);

		MvcResult first = mvc.perform(payment(newGrant.getGrantRef(), "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.amount").value(10000))
			.andReturn();

		MvcResult repeated = mvc.perform(payment(newGrant.getGrantRef(), "2")).andExpect(status().isOk()).andReturn();

		assertThat(objectMapper.readTree(repeated.getResponse().getContentAsString())).isEqualTo(
			objectMapper.readTree(first.getResponse().getContentAsString()));

		assertState(30_000L, 20_000L, 10_500L, 1L);
		assertThat(requests.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("이미 성공한 회차는 동의 철회 후 정리해도 기존 성공을 반환하고 추가 출금하지 않는다")
	void returnsSuccessInsteadOfAllowingAnotherPayment() throws Exception {
		MvcResult paid = mvc.perform(payment(oldGrantRef, "1")).andExpect(status().isOk()).andReturn();

		String transactionRef = objectMapper.readTree(paid.getResponse().getContentAsString())
			.get("transactionRef")
			.asString();

		revokeOldGrant();

		mvc.perform(resolution(oldGrantRef, "1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.payment.transactionRef").value(transactionRef));

		AccountAccessGrant newGrant = createGrant(newSourceId);

		// 성공한 회차에서 임의로 다음 시도를 보내도 중복 납부는 거절한다.
		mvc.perform(payment(newGrant.getGrantRef(), "2")).andExpect(status().isConflict());

		assertState(20_000L, 30_000L, 10_500L, 1L);

		assertThat(controls.findByContractIdAndInstallmentNumber(123L, 1L).orElseThrow().getAttemptNumber()).isEqualTo(
			1L);
	}

	@Test
	@DisplayName("정리 요청을 반복해도 허용 시도 번호를 계속 증가시키지 않는다")
	void repeatedResolutionDoesNotKeepAdvancing() throws Exception {
		revokeOldGrant();

		for (int index = 0; index < 2; index++) {
			mvc.perform(resolution(oldGrantRef, "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("RETRY_ALLOWED"))
				.andExpect(jsonPath("$.nextAttemptNumber").value(2));
		}

		assertThat(controls.count()).isEqualTo(1L);
		assertThat(controls.findByContractIdAndInstallmentNumber(123L, 1L).orElseThrow().getAttemptNumber()).isEqualTo(
			2L);

		assertState(30_000L, 30_000L, 500L, 0L);
	}

	@Test
	@DisplayName("농업 서버 토큰은 정리 API를 호출할 수 없다")
	void rejectsFarmToken() throws Exception {
		mvc.perform(post(RESOLUTION_URL).header("Authorization", "Bearer " + FARM_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(body(oldGrantRef, "1"))).andExpect(status().isForbidden());

		assertThat(controls.count()).isZero();
		assertState(30_000L, 30_000L, 500L, 0L);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"Bearer invalid-test-token", "Basic invalid-test-token"})
	@DisplayName("서버 토큰이 없거나 잘못되면 제어 행 생성 전에 거절한다")
	void rejectsInvalidAuthentication(String authorization) throws Exception {
		MockHttpServletRequestBuilder request = post(RESOLUTION_URL).contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(body(oldGrantRef, "1"));

		if (authorization != null) {
			request.header("Authorization", authorization);
		}

		mvc.perform(request).andExpect(status().isUnauthorized());

		assertThat(controls.count()).isZero();
		assertState(30_000L, 30_000L, 500L, 0L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "null", "1.0", "\"1\"", "9223372036854775808"})
	@DisplayName("잘못된 시도 번호는 400을 반환하고 이전 시도를 정리하지 않는다")
	void rejectsInvalidAttemptNumber(String token) throws Exception {
		mvc.perform(resolution(oldGrantRef, token)).andExpect(status().isBadRequest());

		assertThat(controls.count()).isZero();
		assertState(30_000L, 30_000L, 500L, 0L);
	}

	@Test
	@DisplayName("지원하지 않는 응답 형식이면 정리 실행 전에 406으로 거절한다")
	void rejectsUnsupportedAcceptBeforeResolution() throws Exception {
		mvc.perform(resolution(oldGrantRef, "1").accept(MediaType.APPLICATION_XML))
			.andExpect(status().isNotAcceptable());

		assertThat(controls.count()).isZero();
		assertState(30_000L, 30_000L, 500L, 0L);
	}

	@Test
	@DisplayName("출금이 먼저 제어 행을 잠그면 정리는 커밋을 기다렸다가 기존 성공을 반환한다")
	void resolutionWaitsForPaymentAndReturnsCommittedSuccess() throws Exception {
		PremiumPaymentControlService controlTarget = AopTestUtils.getUltimateTargetObject(controlService);

		PremiumPaymentResolutionService resolutionTarget = AopTestUtils.getUltimateTargetObject(resolutions);

		CountDownLatch paymentPaused = new CountDownLatch(1);
		CountDownLatch releasePayment = new CountDownLatch(1);
		CountDownLatch resolutionEntered = new CountDownLatch(1);

		doAnswer(invocation -> {
			invocation.callRealMethod();

			// 제어 행 잠금은 실제 금융거래 트랜잭션이 끝날 때까지 유지된다.
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();

			paymentPaused.countDown();
			awaitLatch(releasePayment);

			return null;
		}).when(controlTarget).bindForPayment(any(PremiumPaymentRequest.class));
		doAnswer(invocation -> {
			resolutionEntered.countDown();

			return invocation.callRealMethod();
		}).when(resolutionTarget).resolve(eq(ServiceCode.INSURANCE), any(PremiumPaymentRequest.class));
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			try {
				Future<MvcResult> paymentTask = executor.submit(
					() -> mvc.perform(payment(oldGrantRef, "1")).andReturn());

				awaitLatch(paymentPaused);

				Future<MvcResult> resolutionTask = executor.submit(
					() -> mvc.perform(resolution(oldGrantRef, "1")).andReturn());

				awaitLatch(resolutionEntered);

				// 출금 트랜잭션이 제어 행을 잠그고 있으므로 정리는 완료될 수 없다.
				assertThatThrownBy(() -> resolutionTask.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(
					TimeoutException.class);

				releasePayment.countDown();

				MvcResult paymentResult = paymentTask.get(20, TimeUnit.SECONDS);

				MvcResult resolutionResult = resolutionTask.get(20, TimeUnit.SECONDS);

				assertThat(paymentResult.getResponse().getStatus()).isEqualTo(200);

				assertThat(resolutionResult.getResponse().getStatus()).isEqualTo(200);

				String transactionRef = objectMapper.readTree(paymentResult.getResponse().getContentAsString())
					.get("transactionRef")
					.asString();

				assertThat(objectMapper.readTree(resolutionResult.getResponse().getContentAsString())
					.get("status")
					.asString()).isEqualTo("PAID");

				assertThat(objectMapper.readTree(resolutionResult.getResponse().getContentAsString())
					.get("payment")
					.get("transactionRef")
					.asString()).isEqualTo(transactionRef);

				assertState(20_000L, 30_000L, 10_500L, 1L);

				assertThat(
					controls.findByContractIdAndInstallmentNumber(123L, 1L).orElseThrow().getAttemptNumber()).isEqualTo(
					1L);
			} finally {
				releasePayment.countDown();
				executor.shutdownNow();
			}
		}
	}

	@Test
	@DisplayName("정리가 먼저 제어 행을 잠그면 이전 출금은 커밋을 기다린 뒤 차단된다")
	void latePaymentWaitsForResolutionAndIsRejected() throws Exception {
		PremiumPaymentControlService controlTarget = AopTestUtils.getUltimateTargetObject(controlService);

		PremiumPaymentResolutionService resolutionTarget = AopTestUtils.getUltimateTargetObject(resolutions);

		revokeOldGrant();

		CountDownLatch resolutionPaused = new CountDownLatch(1);
		CountDownLatch releaseResolution = new CountDownLatch(1);
		CountDownLatch paymentEntered = new CountDownLatch(1);

		doAnswer(invocation -> {
			PremiumPaymentResolutionResponse response = (PremiumPaymentResolutionResponse)invocation.callRealMethod();

			assertThat(response.status()).isEqualTo(PremiumPaymentResolutionResponse.Status.RETRY_ALLOWED);

			// 서비스 본문은 끝났지만 바깥 트랜잭션은 아직 커밋되지 않은 시점이다.
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();

			resolutionPaused.countDown();
			awaitLatch(releaseResolution);

			return response;
		}).when(resolutionTarget).resolve(eq(ServiceCode.INSURANCE), any(PremiumPaymentRequest.class));
		doAnswer(invocation -> {
			paymentEntered.countDown();

			return invocation.callRealMethod();
		}).when(controlTarget).bindForPayment(any(PremiumPaymentRequest.class));
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			try {
				Future<MvcResult> resolutionTask = executor.submit(
					() -> mvc.perform(resolution(oldGrantRef, "1")).andReturn());

				awaitLatch(resolutionPaused);

				Future<MvcResult> paymentTask = executor.submit(
					() -> mvc.perform(payment(oldGrantRef, "1")).andReturn());

				awaitLatch(paymentEntered);

				// 정리 트랜잭션이 잠금을 유지하는 동안 이전 출금도 완료될 수 없다.
				assertThatThrownBy(() -> paymentTask.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(
					TimeoutException.class);

				releaseResolution.countDown();

				MvcResult resolutionResult = resolutionTask.get(20, TimeUnit.SECONDS);

				MvcResult paymentResult = paymentTask.get(20, TimeUnit.SECONDS);

				assertThat(resolutionResult.getResponse().getStatus()).isEqualTo(200);

				assertThat(objectMapper.readTree(resolutionResult.getResponse().getContentAsString())
					.get("status")
					.asString()).isEqualTo("RETRY_ALLOWED");

				// 기존 동의의 403 검사보다 먼저 시도 번호 검증에서 차단된다.
				assertThat(paymentResult.getResponse().getStatus()).isEqualTo(409);

				assertState(30_000L, 30_000L, 500L, 0L);

				assertThat(
					controls.findByContractIdAndInstallmentNumber(123L, 1L).orElseThrow().getAttemptNumber()).isEqualTo(
					2L);
			} finally {
				releaseResolution.countDown();
				executor.shutdownNow();
			}
		}

		// 차단된 이전 요청과 달리 허용된 다음 시도는 새 계좌로 납부할 수 있다.
		AccountAccessGrant newGrant = createGrant(newSourceId);

		mvc.perform(payment(newGrant.getGrantRef(), "2")).andExpect(status().isOk());

		assertState(30_000L, 20_000L, 10_500L, 1L);
	}

	private void awaitLatch(CountDownLatch latch) throws InterruptedException {
		if (!latch.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시성 테스트의 실행 지점에 도달하지 못했습니다.");
		}
	}

	private MockHttpServletRequestBuilder payment(String grantRef, String attemptNumber) {
		return post(PAYMENT_URL).header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(body(grantRef, attemptNumber));
	}

	private MockHttpServletRequestBuilder resolution(String grantRef, String attemptNumber) {
		return post(RESOLUTION_URL).header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(body(grantRef, attemptNumber));
	}

	private String body(String grantRef, String attemptNumber) {
		return """
			{
			  "contractId": 123,
			  "installmentNumber": 1,
			  "externalMemberId": "42",
			  "grantRef": "%s",
			  "amount": 10000,
			  "attemptNumber": %s
			}
			""".formatted(grantRef, attemptNumber);
	}

	private BankAccount createCustomerAccount(String number) {
		BankAccount account = BankAccount.openCustomerAccount(customerId, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));

		// 테스트 전용 초기 잔액.
		account.credit(30_000L);

		return accounts.saveAndFlush(account);
	}

	private AccountAccessGrant createGrant(Long accountId) {
		return grants.saveAndFlush(
			new AccountAccessGrant(linkId, customerId, ServiceCode.INSURANCE, accountId, Scope.PREMIUM_PAYMENT, "v1",
				nowUtc().minusMinutes(1), null));
	}

	private void revokeOldGrant() {
		AccountAccessGrant grant = grants.findById(oldGrantId).orElseThrow();

		grant.revoke(nowUtc());

		grants.saveAndFlush(grant);
	}

	private void assertState(long sourceBalance, long newSourceBalance, long insurerBalance, long transactionCount) {
		assertThat(accounts.findById(sourceId).orElseThrow().getBalance()).isEqualTo(sourceBalance);

		assertThat(accounts.findById(newSourceId).orElseThrow().getBalance()).isEqualTo(newSourceBalance);

		assertThat(accounts.findById(insurerId).orElseThrow().getBalance()).isEqualTo(insurerBalance);

		assertThat(transactions.count()).isEqualTo(transactionCount);
		assertThat(entries.count()).isEqualTo(transactionCount * 2);
		assertThat(events.count()).isEqualTo(transactionCount);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}