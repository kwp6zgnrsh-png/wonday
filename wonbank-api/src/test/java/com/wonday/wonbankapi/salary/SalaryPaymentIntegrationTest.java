package com.wonday.wonbankapi.salary;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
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

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.outbox.dto.TransactionSucceededEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResolutionResponse;
import com.wonday.wonbankapi.salary.repository.SalaryPaymentControlRepository;
import com.wonday.wonbankapi.salary.service.SalaryPaymentControlService;
import com.wonday.wonbankapi.salary.service.SalaryPaymentResolutionService;
import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Tag("integration")
@DisplayName("농업 서버 급여 지급 API 통합 테스트")
class SalaryPaymentIntegrationTest {

	private static final String URL = "/api/internal/salary-payments";
	private static final String FARM_TOKEN = "salary-farm-test-token";
	private static final String INSURANCE_TOKEN = "salary-insurance-test-token";

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_salary_payment_test");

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
		properties.add("wonbank.insurer.operating-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> FARM_TOKEN);
		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);

		properties.add("wonbank.outbox.enabled", () -> false);
	}

	@Autowired
	private MockMvc mockMvc;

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
	private BankTransactionRepository transactions;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private Clock clock;

	@Autowired
	private SalaryPaymentControlRepository salaryControls;

	@MockitoSpyBean
	private BankEntryRepository entries;

	@MockitoSpyBean
	private OutboxEventRepository events;

	@MockitoSpyBean
	private TransactionOutboxService outboxService;

	@MockitoSpyBean
	private SalaryPaymentControlService salaryControlService;

	@MockitoSpyBean
	private SalaryPaymentResolutionService salaryResolutions;

	private Party employer;
	private Party firstWorker;
	private Party secondWorker;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		salaryControls.deleteAll();
		grants.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		employer = createParty("employer01", "101", "1002000000001", 500_000L);
		firstWorker = createParty("worker01", "42", "1002000000002", 10_000L);
		secondWorker = createParty("worker02", "43", "1002000000003", 0L);
	}

	@Test
	@DisplayName("농업 서버 토큰과 두 동의로 급여·원장·outbox를 함께 저장한다")
	void paysSalaryWithoutSessionOrCsrf() throws Exception {
		MvcResult result = mockMvc.perform(pay(body(789L, employer, firstWorker, "120000")))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.workAssignmentId").value(789))
			.andExpect(jsonPath("$.employerAccountRef").value(employer.accountRef()))
			.andExpect(jsonPath("$.workerAccountRef").value(firstWorker.accountRef()))
			.andExpect(jsonPath("$.amount").value(120000))
			.andExpect(jsonPath("$.currency").value("KRW"))
			.andReturn();

		assertState(380_000L, 130_000L, 0L, 1L);

		BankTransaction transaction = transactions.findAll().getFirst();

		assertThat(transaction.getClientService()).isEqualTo(ClientService.FARM);
		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.SALARY);
		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.getBusinessReference()).isEqualTo("salary:789");
		assertThat(transaction.getSourceAccountId()).isEqualTo(employer.accountId());
		assertThat(transaction.getDestinationAccountId()).isEqualTo(firstWorker.accountId());
		assertThat(transaction.getDebitGrantId()).isEqualTo(employer.paymentGrantId());
		assertThat(transaction.getCreditGrantId()).isEqualTo(firstWorker.receiveGrantId());
		assertThat(transaction.getDepositorName()).isEqualTo(employer.name());

		assertThat(readString(result, "$.transactionRef")).isEqualTo(transaction.getTransactionRef());

		List<BankEntry> ledger = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId());

		assertThat(ledger).hasSize(2);
		assertThat(ledger.get(0).getAccountId()).isEqualTo(employer.accountId());
		assertThat(ledger.get(0).getAmountSigned()).isEqualTo(-120_000L);
		assertThat(ledger.get(1).getAccountId()).isEqualTo(firstWorker.accountId());
		assertThat(ledger.get(1).getAmountSigned()).isEqualTo(120_000L);

		OffsetDateTime completedAt = OffsetDateTime.parse(readString(result, "$.completedAt"));

		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));

		assertThat(requests.findAll().getFirst().isCompleted()).isTrue();
	}

	@Test
	@DisplayName("같은 근로배정 재요청은 기존 응답과 이벤트를 유지하고 추가 출금하지 않는다")
	void repeatedRequestPaysOnce() throws Exception {
		String request = body(789L, employer, firstWorker, "120000");

		MvcResult first = mockMvc.perform(pay(request)).andExpect(status().isOk()).andReturn();

		OutboxEvent originalEvent = events.findAll().getFirst();
		String originalEventRef = originalEvent.getEventRef();
		String originalPayload = originalEvent.getPayload();

		mockMvc.perform(pay(request))
			.andExpect(status().isOk())
			.andExpect(content().json(first.getResponse().getContentAsString()));

		assertState(380_000L, 130_000L, 0L, 1L);

		OutboxEvent replayedEvent = events.findAll().getFirst();

		assertThat(replayedEvent.getEventRef()).isEqualTo(originalEventRef);
		assertThat(replayedEvent.getPayload()).isEqualTo(originalPayload);
	}

	@Test
	@DisplayName("같은 근로배정의 지급 금액을 변경하면 거절하고 이벤트를 추가하지 않는다")
	void rejectsChangedAmount() throws Exception {
		mockMvc.perform(pay(body(789L, employer, firstWorker, "120000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(789L, employer, firstWorker, "130000")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("SALARY_PAYMENT_CONFLICT"));

		assertState(380_000L, 130_000L, 0L, 1L);
	}

	@Test
	@DisplayName("같은 근로배정의 근로자를 변경하면 거절한다")
	void rejectsChangedWorker() throws Exception {
		mockMvc.perform(pay(body(789L, employer, firstWorker, "120000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(789L, employer, secondWorker, "120000"))).andExpect(status().isConflict());

		assertState(380_000L, 130_000L, 0L, 1L);
	}

	@Test
	@DisplayName("다른 근로배정은 별도의 급여와 이벤트로 저장한다")
	void paysDifferentAssignments() throws Exception {
		mockMvc.perform(pay(body(789L, employer, firstWorker, "120000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(790L, employer, firstWorker, "120000"))).andExpect(status().isOk());

		assertState(260_000L, 250_000L, 0L, 2L);

		assertThat(events.findAll()).extracting(OutboxEvent::getEventRef).doesNotHaveDuplicates();
	}

	@Test
	@DisplayName("동일한 동시 요청은 한 번만 지급하고 이벤트도 한 건만 저장한다")
	void concurrentSameRequestPaysOnce() throws Exception {
		String request = body(789L, employer, firstWorker, "120000");

		List<MvcResult> results = concurrently(() -> mockMvc.perform(pay(request)).andReturn(),
			() -> mockMvc.perform(pay(request)).andReturn());

		assertStatuses(results, 200, 200);

		assertThat(readString(results.get(0), "$.transactionRef")).isEqualTo(
			readString(results.get(1), "$.transactionRef"));

		assertState(380_000L, 130_000L, 0L, 1L);
	}

	@Test
	@DisplayName("서로 다른 근로자에게 동시에 지급해도 고용주 잔액을 초과하지 않는다")
	void concurrentWorkersCannotOverdrawEmployer() throws Exception {
		List<MvcResult> results = concurrently(
			() -> mockMvc.perform(pay(body(789L, employer, firstWorker, "300000"))).andReturn(),
			() -> mockMvc.perform(pay(body(790L, employer, secondWorker, "300000"))).andReturn());

		assertStatuses(results, 200, 409);

		if (results.get(0).getResponse().getStatus() == 200) {
			assertState(200_000L, 310_000L, 0L, 1L);
		} else {
			assertState(200_000L, 10_000L, 300_000L, 1L);
		}
	}

	@Test
	@DisplayName("반대 방향의 동시 급여 지급도 잔액 합계와 거래별 이벤트를 보존한다")
	void concurrentOppositePaymentsPreserveBalances() throws Exception {
		List<MvcResult> results = concurrently(
			() -> mockMvc.perform(pay(body(789L, employer, firstWorker, "120000"))).andReturn(),
			() -> mockMvc.perform(pay(body(790L, firstWorker, employer, "5000"))).andReturn());

		assertStatuses(results, 200, 200);
		assertState(385_000L, 125_000L, 0L, 2L);
	}

	@Test
	@DisplayName("원장 저장 실패 시 잔액·거래·멱등성 기록·outbox를 모두 롤백한다")
	void entryFailureRollsBackEverything() throws Exception {
		doThrow(new IllegalStateException("테스트용 원장 저장 실패")).when(entries).saveAllAndFlush(any());

		mockMvc.perform(pay(body(789L, employer, firstWorker, "120000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@Test
	@DisplayName("outbox 저장 실패 시 잔액·거래·원장·멱등성 기록을 모두 롤백한다")
	void outboxFailureRollsBackEverything() throws Exception {
		doThrow(new IllegalStateException("테스트용 outbox 저장 실패")).when(events).saveAndFlush(any(OutboxEvent.class));

		mockMvc.perform(pay(body(789L, employer, firstWorker, "120000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@Test
	@DisplayName("outbox가 실제 저장된 후 실패해도 이벤트와 금융 기록을 모두 롤백한다")
	void failureAfterOutboxInsertRollsBackEverything() throws Exception {
		TransactionOutboxService outboxSpy = AopTestUtils.getUltimateTargetObject(outboxService);

		doAnswer(invocation -> {
			OutboxEvent saved = (OutboxEvent)invocation.callRealMethod();

			assertThat(saved.getId()).isNotNull();

			throw new IllegalStateException("테스트용 outbox 저장 후 실패");
		}).when(outboxSpy).recordSucceeded(any(BankTransaction.class));

		mockMvc.perform(pay(body(789L, employer, firstWorker, "120000")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("다른 계좌의 출금 또는 수령 동의는 MySQL FK가 거절한다")
	void databaseRejectsGrantForDifferentAccount(boolean invalidDebit) {
		Long debitGrantId = invalidDebit ? firstWorker.paymentGrantId() : employer.paymentGrantId();

		Long creditGrantId = invalidDebit ? firstWorker.receiveGrantId() : employer.receiveGrantId();

		BankTransaction invalid = BankTransaction.requestSalaryPayment(999L, employer.accountId(),
			firstWorker.accountId(), debitGrantId, creditGrantId, 1_000L, employer.name(), nowUtc());

		String expectedConstraint = invalidDebit ? "fk_bank_transaction_grant" : "fk_bank_transaction_credit_grant";

		assertThatThrownBy(() -> transactions.saveAndFlush(invalid)).isInstanceOf(DataIntegrityViolationException.class)
			.hasStackTraceContaining(expectedConstraint);

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@Test
	@DisplayName("서버 토큰이 없으면 401로 거절한다")
	void rejectsMissingToken() throws Exception {
		mockMvc.perform(
				post(URL).contentType(MediaType.APPLICATION_JSON).content(body(789L, employer, firstWorker, "120000")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@Test
	@DisplayName("잘못된 서버 토큰은 401로 거절한다")
	void rejectsInvalidToken() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer wrong-token")
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(789L, employer, firstWorker, "120000"))).andExpect(status().isUnauthorized());

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@Test
	@DisplayName("보험 서버 토큰은 본문 처리 전에 403으로 거절한다")
	void rejectsInsuranceTokenBeforeReadingBody() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer " + INSURANCE_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content("invalid-json"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("SERVICE_ACCESS_DENIED"));

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("출금 또는 수령 동의의 목적이 반대이면 지급하지 않는다")
	void rejectsWrongGrantPurpose(boolean employerSide) throws Exception {
		String request = body(789L, employer, firstWorker, "120000");

		if (employerSide) {
			request = request.replace(employer.paymentGrantRef(), employer.receiveGrantRef());
		} else {
			request = request.replace(firstWorker.receiveGrantRef(), firstWorker.paymentGrantRef());
		}

		assertUnauthorizedPayment(request);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("고용주 또는 근로자 동의가 철회됐으면 지급하지 않는다")
	void rejectsRevokedGrant(boolean employerSide) throws Exception {
		revokeGrant(employerSide);

		assertUnauthorizedPayment(body(789L, employer, firstWorker, "120000"));
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("고용주 또는 근로자 동의가 만료됐으면 지급하지 않는다")
	void rejectsExpiredGrant(boolean employerSide) throws Exception {
		Long grantId = employerSide ? employer.paymentGrantId() : firstWorker.receiveGrantId();

		AccountAccessGrant grant = grants.findById(grantId).orElseThrow();

		ReflectionTestUtils.setField(grant, "expiresAt", nowUtc().minusSeconds(1));
		grants.saveAndFlush(grant);

		assertUnauthorizedPayment(body(789L, employer, firstWorker, "120000"));
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("고용주 또는 근로자 회원 연결이 철회됐으면 지급하지 않는다")
	void rejectsRevokedLink(boolean employerSide) throws Exception {
		Long linkId = employerSide ? employer.linkId() : firstWorker.linkId();

		ExternalMemberLink link = links.findById(linkId).orElseThrow();

		link.revoke(nowUtc());
		links.saveAndFlush(link);

		assertUnauthorizedPayment(body(789L, employer, firstWorker, "120000"));
	}

	@Test
	@DisplayName("완료된 지급은 동의 철회 후 재조회해도 이벤트를 추가하지 않는다")
	void completedPaymentCanReplayAfterRevocation() throws Exception {
		String request = body(789L, employer, firstWorker, "120000");

		MvcResult first = mockMvc.perform(pay(request)).andExpect(status().isOk()).andReturn();

		OutboxEvent originalEvent = events.findAll().getFirst();
		String originalEventRef = originalEvent.getEventRef();
		String originalPayload = originalEvent.getPayload();

		revokeGrant(true);

		mockMvc.perform(pay(request))
			.andExpect(status().isOk())
			.andExpect(content().json(first.getResponse().getContentAsString()));

		mockMvc.perform(pay(body(790L, employer, firstWorker, "120000"))).andExpect(status().isForbidden());

		assertState(380_000L, 130_000L, 0L, 1L);

		OutboxEvent replayedEvent = events.findAll().getFirst();

		assertThat(replayedEvent.getEventRef()).isEqualTo(originalEventRef);
		assertThat(replayedEvent.getPayload()).isEqualTo(originalPayload);
	}

	@ParameterizedTest
	@ValueSource(strings = {"120000.75", "120000.0", "1.2e5", "\"120000\"", "null", "0", "-1", "9223372036854775808"})
	@DisplayName("잘못된 급여 금액은 400으로 거절하고 이벤트를 저장하지 않는다")
	void rejectsInvalidAmount(String amountToken) throws Exception {
		mockMvc.perform(pay(body(789L, employer, firstWorker, amountToken)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "789.5", "\"789\"", "9223372036854775808"})
	@DisplayName("잘못된 근로배정 ID는 400으로 거절한다")
	void rejectsInvalidAssignmentId(String assignmentToken) throws Exception {
		String request = body(789L, employer, firstWorker, "120000").replace("\"workAssignmentId\": 789",
			"\"workAssignmentId\": " + assignmentToken);

		mockMvc.perform(pay(request)).andExpect(status().isBadRequest());

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@Test
	@DisplayName("같은 회원을 고용주와 근로자로 지정하면 400으로 거절한다")
	void rejectsSameExternalMember() throws Exception {
		mockMvc.perform(pay(body(789L, employer, employer, "120000"))).andExpect(status().isBadRequest());

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@Test
	@DisplayName("성공한 근로배정에도 소수 금액 요청은 400으로 거절한다")
	void rejectsDecimalAfterSuccess() throws Exception {
		mockMvc.perform(pay(body(789L, employer, firstWorker, "120000"))).andExpect(status().isOk());

		mockMvc.perform(pay(body(789L, employer, firstWorker, "120000.75"))).andExpect(status().isBadRequest());

		assertState(380_000L, 130_000L, 0L, 1L);
	}

	@Test
	@DisplayName("미지원 Content-Type은 415로 거절한다")
	void rejectsUnsupportedContentType() throws Exception {
		mockMvc.perform(post(URL).header("Authorization", "Bearer " + FARM_TOKEN)
			.contentType(MediaType.TEXT_PLAIN)
			.content(body(789L, employer, firstWorker, "120000"))).andExpect(status().isUnsupportedMediaType());

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("출금 또는 수령 동의 철회 후 이전 시도를 차단하고 새 동의로 한 번 지급한다")
	void paysWithNewGrantAfterBlockingOldAttempt(boolean employerSide) throws Exception {
		revokeGrant(employerSide);

		String original = salaryAttemptBody(employer, firstWorker, "1");

		mockMvc.perform(pay(original)).andExpect(status().isForbidden());

		assertState(500_000L, 10_000L, 0L, 0L);

		mockMvc.perform(salaryResolution(original))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("RETRY_ALLOWED"))
			.andExpect(jsonPath("$.nextAttemptNumber").value(2));

		Party payer = employerSide ? renewSalaryGrant(employer, true) : employer;

		Party recipient = employerSide ? firstWorker : renewSalaryGrant(firstWorker, false);

		String next = salaryAttemptBody(payer, recipient, "2");

		MvcResult paid = mockMvc.perform(pay(next)).andExpect(status().isOk()).andReturn();

		String transactionRef = readString(paid, "$.transactionRef");

		// 같은 새 요청을 반복해도 추가 지급하지 않는다.
		mockMvc.perform(pay(next))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.transactionRef").value(transactionRef));

		// 이전 번호의 늦은 요청도 추가 지급하지 못한다.
		mockMvc.perform(pay(original)).andExpect(status().isConflict());

		// 이전 정리 요청을 다시 보내면 실제 성공 결과를 회수한다.
		mockMvc.perform(salaryResolution(original))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.payment.transactionRef").value(transactionRef));

		assertState(380_000L, 130_000L, 0L, 1L);

		assertThat(salaryControls.findAll().getFirst().getAttemptNumber()).isEqualTo(2L);
	}

	@Test
	@DisplayName("지급이 먼저 제어 행을 잠그면 정리는 기다린 뒤 기존 성공을 반환한다")
	void resolutionWaitsForSalaryAndReturnsSuccess() throws Exception {
		SalaryPaymentControlService controlTarget = AopTestUtils.getUltimateTargetObject(salaryControlService);

		SalaryPaymentResolutionService resolutionTarget = AopTestUtils.getUltimateTargetObject(salaryResolutions);

		CountDownLatch paymentPaused = new CountDownLatch(1);
		CountDownLatch releasePayment = new CountDownLatch(1);
		CountDownLatch resolutionEntered = new CountDownLatch(1);

		// 트랜잭션 프록시가 아닌 원본 spy에 동작을 설정한다.
		doAnswer(invocation -> {
			invocation.callRealMethod();

			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();

			paymentPaused.countDown();
			awaitSalaryLatch(releasePayment);

			return null;
		}).when(controlTarget).bindForPayment(any());

		doAnswer(invocation -> {
			resolutionEntered.countDown();
			return invocation.callRealMethod();
		}).when(resolutionTarget).resolve(eq(ServiceCode.FARM), any());

		String original = salaryAttemptBody(employer, firstWorker, "1");

		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<MvcResult> paymentTask = executor.submit(() -> mockMvc.perform(pay(original)).andReturn());

			awaitSalaryLatch(paymentPaused);

			Future<MvcResult> resolutionTask = executor.submit(
				() -> mockMvc.perform(salaryResolution(original)).andReturn());

			awaitSalaryLatch(resolutionEntered);

			assertThatThrownBy(() -> resolutionTask.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(
				TimeoutException.class);

			releasePayment.countDown();

			MvcResult paymentResult = paymentTask.get(20, TimeUnit.SECONDS);

			MvcResult resolutionResult = resolutionTask.get(20, TimeUnit.SECONDS);

			assertThat(paymentResult.getResponse().getStatus()).isEqualTo(200);
			assertThat(resolutionResult.getResponse().getStatus()).isEqualTo(200);

			String transactionRef = readString(paymentResult, "$.transactionRef");

			assertThat(readString(resolutionResult, "$.status")).isEqualTo("PAID");

			assertThat(readString(resolutionResult, "$.payment.transactionRef")).isEqualTo(transactionRef);

			assertState(380_000L, 130_000L, 0L, 1L);

			assertThat(salaryControls.findAll().getFirst().getAttemptNumber()).isEqualTo(1L);
		} finally {
			releasePayment.countDown();
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("정리가 먼저 제어 행을 잠그면 이전 지급은 기다린 뒤 차단된다")
	void oldSalaryWaitsForResolutionAndIsBlocked() throws Exception {
		SalaryPaymentControlService controlTarget = AopTestUtils.getUltimateTargetObject(salaryControlService);

		SalaryPaymentResolutionService resolutionTarget = AopTestUtils.getUltimateTargetObject(salaryResolutions);

		CountDownLatch resolutionPaused = new CountDownLatch(1);
		CountDownLatch releaseResolution = new CountDownLatch(1);
		CountDownLatch paymentEntered = new CountDownLatch(1);

		doAnswer(invocation -> {
			SalaryPaymentResolutionResponse response = (SalaryPaymentResolutionResponse)invocation.callRealMethod();

			assertThat(response.status()).isEqualTo(SalaryPaymentResolutionResponse.Status.RETRY_ALLOWED);

			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();

			resolutionPaused.countDown();
			awaitSalaryLatch(releaseResolution);

			return response;
		}).when(resolutionTarget).resolve(eq(ServiceCode.FARM), any());

		doAnswer(invocation -> {
			paymentEntered.countDown();
			return invocation.callRealMethod();
		}).when(controlTarget).bindForPayment(any());

		String original = salaryAttemptBody(employer, firstWorker, "1");

		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<MvcResult> resolutionTask = executor.submit(
				() -> mockMvc.perform(salaryResolution(original)).andReturn());

			awaitSalaryLatch(resolutionPaused);

			Future<MvcResult> paymentTask = executor.submit(() -> mockMvc.perform(pay(original)).andReturn());

			awaitSalaryLatch(paymentEntered);

			assertThatThrownBy(() -> paymentTask.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

			releaseResolution.countDown();

			MvcResult resolutionResult = resolutionTask.get(20, TimeUnit.SECONDS);

			MvcResult paymentResult = paymentTask.get(20, TimeUnit.SECONDS);

			assertThat(resolutionResult.getResponse().getStatus()).isEqualTo(200);
			assertThat(readString(resolutionResult, "$.status")).isEqualTo("RETRY_ALLOWED");

			assertThat(paymentResult.getResponse().getStatus()).isEqualTo(409);

			assertState(500_000L, 10_000L, 0L, 0L);

			assertThat(salaryControls.findAll().getFirst().getAttemptNumber()).isEqualTo(2L);
		} finally {
			releaseResolution.countDown();
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("보험 서버 토큰은 급여 지급 시도를 정리할 수 없다")
	void insuranceCannotResolveSalary() throws Exception {
		mockMvc.perform(post(URL + "/resolve").header("Authorization", "Bearer " + INSURANCE_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(salaryAttemptBody(employer, firstWorker, "1"))).andExpect(status().isForbidden());

		assertThat(salaryControls.count()).isZero();
		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "null", "1.0", "\"1\"", "9223372036854775808"})
	@DisplayName("잘못된 시도 번호는 제어 행을 생성하기 전에 거절한다")
	void rejectsInvalidSalaryAttempt(String attemptToken) throws Exception {
		mockMvc.perform(salaryResolution(salaryAttemptBody(employer, firstWorker, attemptToken)))
			.andExpect(status().isBadRequest());

		assertThat(salaryControls.count()).isZero();
		assertState(500_000L, 10_000L, 0L, 0L);
	}

	@Test
	@DisplayName("XML 응답 요청은 시도 정리 전에 406으로 거절한다")
	void rejectsXmlBeforeSalaryResolution() throws Exception {
		mockMvc.perform(
				salaryResolution(salaryAttemptBody(employer, firstWorker, "1")).accept(MediaType.APPLICATION_XML))
			.andExpect(status().isNotAcceptable())
			.andExpect(header().string("Cache-Control", "no-store"));

		assertThat(salaryControls.count()).isZero();
		assertState(500_000L, 10_000L, 0L, 0L);
	}

	private MockHttpServletRequestBuilder salaryResolution(String request) {
		return post(URL + "/resolve")
			.header("Authorization", "Bearer " + FARM_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(request);
	}

	private String salaryAttemptBody(
		Party payer,
		Party recipient,
		String attemptToken
	) {
		return """
			{
			  "workAssignmentId": 789,
			  "employerExternalMemberId": "%s",
			  "workerExternalMemberId": "%s",
			  "employerGrantRef": "%s",
			  "workerGrantRef": "%s",
			  "amount": 120000,
			  "attemptNumber": %s
			}
			""".formatted(
			payer.externalMemberId(),
			recipient.externalMemberId(),
			payer.paymentGrantRef(),
			recipient.receiveGrantRef(),
			attemptToken
		);
	}

	private Party renewSalaryGrant(Party party, boolean paymentSide) {
		ExternalMemberLink link =
			links.findById(party.linkId()).orElseThrow();

		BankCustomer customer =
			customers.findById(link.getCustomerId()).orElseThrow();

		BankAccount account =
			accounts.findById(party.accountId()).orElseThrow();

		AccountAccessGrant renewed = createGrant(
			customer,
			account,
			link,
			paymentSide ? Scope.SALARY_PAYMENT : Scope.SALARY_RECEIVE
		);

		return new Party(
			party.externalMemberId(),
			party.name(),
			party.accountId(),
			party.accountRef(),
			party.linkId(),
			paymentSide ? renewed.getId() : party.paymentGrantId(),
			paymentSide ? renewed.getGrantRef() : party.paymentGrantRef(),
			paymentSide ? party.receiveGrantId() : renewed.getId(),
			paymentSide ? party.receiveGrantRef() : renewed.getGrantRef()
		);
	}

	private static void awaitSalaryLatch(CountDownLatch latch)
		throws InterruptedException {
		if (!latch.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("급여 지급 경합 제어 대기 실패");
		}
	}

	private Party createParty(String loginId, String externalMemberId, String number, long initialBalance) {
		String name = "농업 고객" + externalMemberId;

		BankCustomer customer = customers.saveAndFlush(
			new BankCustomer(loginId, passwordEncoder.encode("TestPassword123!"), name, "01012345678",
				NationalityType.DOMESTIC, nowUtc().minusDays(1)));

		BankAccount account = BankAccount.openCustomerAccount(customer.getId(), "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));

		// 실제 자금 공급 정책과 별개인 테스트 전용 초기 잔액.
		if (initialBalance > 0) {
			account.credit(initialBalance);
		}

		account = accounts.saveAndFlush(account);

		ExternalMemberLink link = links.saveAndFlush(
			new ExternalMemberLink(customer.getId(), ServiceCode.FARM, externalMemberId, nowUtc().minusDays(1)));

		// 다른 근로배정에서 역할이 바뀌는 경우를 위해 양쪽 동의를 준비한다.
		AccountAccessGrant paymentGrant = createGrant(customer, account, link, Scope.SALARY_PAYMENT);

		AccountAccessGrant receiveGrant = createGrant(customer, account, link, Scope.SALARY_RECEIVE);

		return new Party(externalMemberId, name, account.getId(), account.getAccountRef(), link.getId(),
			paymentGrant.getId(), paymentGrant.getGrantRef(), receiveGrant.getId(), receiveGrant.getGrantRef());
	}

	private AccountAccessGrant createGrant(BankCustomer customer, BankAccount account, ExternalMemberLink link,
		Scope scope) {
		return grants.saveAndFlush(
			new AccountAccessGrant(link.getId(), customer.getId(), ServiceCode.FARM, account.getId(), scope, "v1",
				nowUtc().minusHours(1), null));
	}

	private void revokeGrant(boolean employerSide) {
		Long grantId = employerSide ? employer.paymentGrantId() : firstWorker.receiveGrantId();

		AccountAccessGrant grant = grants.findById(grantId).orElseThrow();

		grant.revoke(nowUtc());
		grants.saveAndFlush(grant);
	}

	private void assertUnauthorizedPayment(String request) throws Exception {
		mockMvc.perform(pay(request))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("SALARY_PAYMENT_NOT_AUTHORIZED"));

		assertState(500_000L, 10_000L, 0L, 0L);
	}

	private void assertState(long expectedEmployerBalance, long expectedFirstBalance, long expectedSecondBalance,
		long expectedTransactionCount) {
		long employerBalance = balance(employer);
		long firstBalance = balance(firstWorker);
		long secondBalance = balance(secondWorker);

		assertThat(employerBalance).isEqualTo(expectedEmployerBalance);
		assertThat(firstBalance).isEqualTo(expectedFirstBalance);
		assertThat(secondBalance).isEqualTo(expectedSecondBalance);
		assertThat(employerBalance + firstBalance + secondBalance).isEqualTo(510_000L);

		assertThat(transactions.count()).isEqualTo(expectedTransactionCount);
		assertThat(entries.count()).isEqualTo(expectedTransactionCount * 2);
		assertThat(requests.count()).isEqualTo(expectedTransactionCount);
		assertThat(events.count()).isEqualTo(expectedTransactionCount);

		for (BankTransaction transaction : transactions.findAll()) {
			assertEvent(transaction);
		}
	}

	// DTO 변환 시 시간대 보정의 영향을 피하고 저장된 JSON을 직접 검증한다.
	private void assertEvent(BankTransaction transaction) {
		OutboxEvent event = events.findByTransactionIdAndEventType(transaction.getId(),
			OutboxEvent.TRANSACTION_SUCCEEDED).orElseThrow();

		assertThat(event.getEventRef()).isNotBlank();
		assertThat(event.getTransactionId()).isEqualTo(transaction.getId());
		assertThat(event.getEventType()).isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
		assertThat(event.getAttemptCount()).isZero();
		assertThat(event.getLockToken()).isNull();
		assertThat(event.getLockedUntil()).isNull();
		assertThat(event.getLastErrorCode()).isNull();
		assertThat(event.getPublishedAt()).isNull();
		assertThat(event.getOccurredAt()).isEqualTo(transaction.getCompletedAt());
		assertThat(event.getNextAttemptAt()).isEqualTo(transaction.getCompletedAt());

		TransactionSucceededEvent payload = objectMapper.readValue(event.getPayload(), TransactionSucceededEvent.class);

		String sourceAccountRef = accounts.findById(transaction.getSourceAccountId()).orElseThrow().getAccountRef();

		String destinationAccountRef = accounts.findById(transaction.getDestinationAccountId())
			.orElseThrow()
			.getAccountRef();

		assertThat(payload.schemaVersion()).isEqualTo(1);
		assertThat(payload.eventRef()).isEqualTo(event.getEventRef());
		assertThat(payload.eventType()).isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(payload.clientService()).isEqualTo(ClientService.FARM);
		assertThat(payload.transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(payload.transactionType()).isEqualTo(TransactionType.SALARY);
		assertThat(payload.businessReference()).isEqualTo(transaction.getBusinessReference());
		assertThat(payload.sourceAccountRef()).isEqualTo(sourceAccountRef);
		assertThat(payload.destinationAccountRef()).isEqualTo(destinationAccountRef);
		assertThat(payload.amount()).isEqualTo(transaction.getAmount());
		assertThat(payload.currency()).isEqualTo("KRW");
		assertThat(payload.status()).isEqualTo(Status.SUCCEEDED);

		// DTOへの変換時のタイムゾーン補正を避け、保存したJSONを直接検証する。
		String occurredAtText = JsonPath.read(event.getPayload(), "$.occurredAt");

		String completedAtText = JsonPath.read(event.getPayload(), "$.completedAt");

		OffsetDateTime occurredAt = OffsetDateTime.parse(occurredAtText);
		OffsetDateTime completedAt = OffsetDateTime.parse(completedAtText);

		assertThat(occurredAt).isEqualTo(completedAt);
		assertThat(occurredAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));
	}

	private long balance(Party party) {
		return accounts.findById(party.accountId()).orElseThrow().getBalance();
	}

	private MockHttpServletRequestBuilder pay(String request) {
		return post(URL).header("Authorization", "Bearer " + FARM_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(request);
	}

	private String body(long assignmentId, Party payer, Party recipient, String amountToken) {
		return """
			{
			  "workAssignmentId": %d,
			  "employerExternalMemberId": "%s",
			  "workerExternalMemberId": "%s",
			  "employerGrantRef": "%s",
			  "workerGrantRef": "%s",
			  "amount": %s
			}
			""".formatted(assignmentId, payer.externalMemberId(), recipient.externalMemberId(), payer.paymentGrantRef(),
			recipient.receiveGrantRef(), amountToken);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private String readString(MvcResult result, String path) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), path);
	}

	private List<MvcResult> concurrently(Callable<MvcResult> firstAction, Callable<MvcResult> secondAction) throws
		Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try {
			Future<MvcResult> first = executor.submit(() -> {
				awaitStart(ready, start);
				return firstAction.call();
			});

			Future<MvcResult> second = executor.submit(() -> {
				awaitStart(ready, start);
				return secondAction.call();
			});

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
		} finally {
			start.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	private void awaitStart(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
		ready.countDown();

		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 급여 지급 시작 대기 시간 초과");
		}
	}

	private void assertStatuses(List<MvcResult> results, int firstStatus, int secondStatus) {
		List<Integer> statuses = results.stream().map(result -> result.getResponse().getStatus()).toList();

		assertThat(statuses).containsExactlyInAnyOrder(firstStatus, secondStatus);
	}

	private record Party(String externalMemberId, String name, Long accountId, String accountRef, Long linkId,
						 Long paymentGrantId, String paymentGrantRef, Long receiveGrantId, String receiveGrantRef) {
	}
}