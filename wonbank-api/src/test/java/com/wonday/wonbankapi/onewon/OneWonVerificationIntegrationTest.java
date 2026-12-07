package com.wonday.wonbankapi.onewon;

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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmResponse;
import com.wonday.wonbankapi.onewon.service.OneWonRecoveryService;
import com.wonday.wonbankapi.onewon.service.OneWonConfirmProcessor;
import com.wonday.wonbankapi.onewon.dto.OneWonStartResponse;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.onewon.service.OneWonCodeGenerator;
import com.wonday.wonbankapi.outbox.dto.TransactionSucceededEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.support.TestDatabase;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Tag("integration")
@DisplayName("1원 입금 인증 및 회원 연결 통합 테스트")
class OneWonVerificationIntegrationTest {

	private static final String API = "/api/internal/one-won-verifications";
	private static final String SOURCE_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String FARM_TOKEN = "test-only-farm-one-won-token";
	private static final String INSURANCE_TOKEN = "test-only-insurance-one-won-token";

	private static final String NAME = "인증 테스트 고객";
	private static final String PHONE = "01012345678";
	private static final String PASSWORD = "TestPassword123!";

	private static final String ACCOUNT_NUMBER = "1002123456789";
	private static final String CODE = "000123";
	private static final String WRONG_CODE = "999999";

	static final TestDatabase MYSQL = TestDatabase.create("wonbank_one_won_test");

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
		properties.add("wonbank.one-won.source-account-ref", () -> SOURCE_REF);
		properties.add("wonbank.insurer.operating-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> FARM_TOKEN);
		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);

		properties.add("wonbank.outbox.enabled", () -> false);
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
	private OneWonVerificationRepository verifications;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private AccountNumberCrypto accountCrypto;

	@Autowired
	private CustomerIdentityCrypto identityCrypto;

	@Autowired
	private PasswordEncoder encoder;

	@MockitoSpyBean
	private Clock clock;

	@MockitoSpyBean
	private BankEntryRepository entries;

	@MockitoSpyBean
	private OutboxEventRepository events;

	@MockitoSpyBean
	private TransactionOutboxService outboxService;

	@MockitoSpyBean
	private OneWonCodeGenerator codeGenerator;

	@MockitoSpyBean
	private ObjectMapper objectMapper;

	@MockitoSpyBean
	private OneWonRecoveryService recoveryService;

	@MockitoSpyBean
	private OneWonConfirmProcessor confirmProcessor;

	private BankCustomer customer;
	private BankAccount source;
	private BankAccount destination;

	@BeforeEach
	void setUp() {
		verifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer insurer = new BankCustomer("test-insurer", encoder.encode(PASSWORD), "테스트 보험사", PHONE,
			NationalityType.DOMESTIC, nowUtc().minusDays(1));

		ReflectionTestUtils.setField(insurer, "customerType", CustomerType.CORPORATE);

		insurer = customers.saveAndFlush(insurer);

		source = newAccount(insurer, "1005123456789");
		ReflectionTestUtils.setField(source, "accountRef", SOURCE_REF);
		ReflectionTestUtils.setField(source, "accountType", AccountType.INSURER_VERIFICATION);

		// 테스트 전용 초기 재원이다.
		source.credit(100L);
		source = accounts.saveAndFlush(source);

		customer = saveIndividual("onewonuser", TestFixtures.IDENTITY_NUMBER);
		destination = accounts.saveAndFlush(newAccount(customer, ACCOUNT_NUMBER));

		doReturn(CODE).when(codeGenerator).generate();
	}

	@AfterEach
	void verifiesOutboxConsistency() {
		// 확인 요청·실패 횟수 변경은 별도의 금융 이벤트를 만들지 않는다.
		assertThat(events.count()).as("커밋된 인증 입금 거래마다 이벤트가 한 건씩 존재해야 한다").isEqualTo(transactions.count());

		for (BankTransaction transaction : transactions.findAll()) {
			assertEvent(transaction);
		}
	}

	@Test
	@DisplayName("1원 입금·원장·outbox를 저장하고 번호 확인 후 회원 연결을 완료한다")
	void completesOneWonVerification() throws Exception {
		MvcResult started = start("start-1").andExpect(status().isCreated())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.code").doesNotExist())
			.andExpect(jsonPath("$.codeHmac").doesNotExist())
			.andExpect(jsonPath("$.depositorName").doesNotExist())
			.andExpect(jsonPath("$.accountRef").doesNotExist())
			.andReturn();

		String reference = reference(started);

		assertThat(balance(source)).isEqualTo(99L);
		assertThat(balance(destination)).isEqualTo(1L);
		assertThat(links.count()).isZero();

		assertOneWonTransactionAndEntries();

		MvcResult confirmed = confirm(FARM_TOKEN, reference, "confirm-1", "42", CODE).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("VERIFIED"))
			.andExpect(jsonPath("$.linkId").isNumber())
			.andExpect(jsonPath("$.accountRef").value(destination.getAccountRef()))
			.andReturn();

		OneWonVerification saved = verification(reference);

		assertThat(saved.getStatus()).isEqualTo(Status.VERIFIED);
		assertThat(saved.getLinkId()).isNotNull();
		assertThat(saved.getFailedAttempts()).isZero();

		ExternalMemberLink linked = links.findById(saved.getLinkId()).orElseThrow();

		assertThat(linked.getCustomerId()).isEqualTo(customer.getId());
		assertThat(linked.getServiceCode()).isEqualTo(ServiceCode.FARM);
		assertThat(linked.getExternalMemberId()).isEqualTo("42");

		String verifiedAt = JsonPath.read(confirmed.getResponse().getContentAsString(), "$.verifiedAt");

		assertThat(OffsetDateTime.parse(verifiedAt).getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(requests.count()).isEqualTo(2L);
		assertThat(requests.findAll()).allSatisfy(request -> assertThat(request.isCompleted()).isTrue());

		assertOneWonTransactionAndEntries();
	}

	@Test
	@DisplayName("보험 서버의 인증 입금도 보험 서비스의 완료 이벤트로 저장한다")
	void recordsInsuranceVerificationEvent() throws Exception {
		startRequest(INSURANCE_TOKEN, "insurance-start", body(ACCOUNT_NUMBER)).andExpect(status().isCreated());

		assertThat(transactions.findAll().getFirst().getClientService().name()).isEqualTo("INSURANCE");

		assertOneWonTransactionAndEntries();
		assertThat(balance(source)).isEqualTo(99L);
		assertThat(balance(destination)).isEqualTo(1L);
	}

	@Test
	@DisplayName("시작 요청 재시도는 같은 결과와 이벤트를 유지하고 추가 입금하지 않는다")
	void replaysStartWithoutAdditionalDeposit() throws Exception {
		MvcResult first = start("start-1").andExpect(status().isCreated()).andReturn();

		OutboxEvent original = events.findAll().getFirst();
		String originalRef = original.getEventRef();
		String originalPayload = original.getPayload();

		MvcResult second = start("start-1").andExpect(status().isCreated()).andReturn();

		assertSameJson(first, second);

		assertThat(balance(source)).isEqualTo(99L);
		assertThat(balance(destination)).isEqualTo(1L);
		assertThat(verifications.count()).isEqualTo(1L);
		assertThat(requests.count()).isEqualTo(1L);

		assertOneWonTransactionAndEntries();

		OutboxEvent replayed = events.findAll().getFirst();

		assertThat(replayed.getEventRef()).isEqualTo(originalRef);
		assertThat(replayed.getPayload()).isEqualTo(originalPayload);
	}

	@Test
	@DisplayName("진행 중인 인증이 있으면 새 요청 키로 추가 입금할 수 없다")
	void rejectsAdditionalPendingStart() throws Exception {
		start("start-1").andExpect(status().isCreated());

		start("start-2").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_CONFLICT"));

		assertThat(balance(source)).isEqualTo(99L);
		assertThat(balance(destination)).isEqualTo(1L);
		assertThat(verifications.count()).isEqualTo(1L);
		assertThat(requests.count()).isEqualTo(1L);

		assertOneWonTransactionAndEntries();
	}

	@Test
	@DisplayName("잘못된 번호의 통신 재시도는 실패 횟수를 중복 증가시키지 않는다")
	void replaysWrongCodeWithoutCountingAgain() throws Exception {
		String reference = startReference();

		MvcResult first = confirm(FARM_TOKEN, reference, "wrong-1", "42", WRONG_CODE).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("INVALID_VERIFICATION_CODE"))
			.andExpect(jsonPath("$.remainingAttempts").value(4))
			.andReturn();

		MvcResult second = confirm(FARM_TOKEN, reference, "wrong-1", "42", WRONG_CODE).andExpect(status().isForbidden())
			.andReturn();

		assertSameJson(first, second);

		assertThat(verification(reference).getFailedAttempts()).isEqualTo(1);
		assertThat(verification(reference).getStatus()).isEqualTo(Status.PENDING);
		assertThat(links.count()).isZero();
		assertThat(requests.count()).isEqualTo(2L);
	}

	@Test
	@DisplayName("같은 확인 요청 키로 번호를 바꾸면 충돌하며 새 키로는 재시도할 수 있다")
	void requiresNewKeyForChangedCode() throws Exception {
		String reference = startReference();

		confirm(FARM_TOKEN, reference, "confirm-1", "42", WRONG_CODE).andExpect(status().isForbidden());

		confirm(FARM_TOKEN, reference, "confirm-1", "42", CODE).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("REQUEST_CONFLICT"));

		assertThat(verification(reference).getFailedAttempts()).isEqualTo(1);
		assertThat(links.count()).isZero();

		confirm(FARM_TOKEN, reference, "confirm-2", "42", CODE).andExpect(status().isOk());

		assertThat(verification(reference).getStatus()).isEqualTo(Status.VERIFIED);
		assertThat(links.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("다섯 번 실패하면 DB에 잠금 상태를 저장하고 올바른 번호도 거부한다")
	void locksAfterFiveFailures() throws Exception {
		String reference = startReference();

		for (int attempt = 1; attempt <= 5; attempt++) {
			int expectedStatus = attempt == 5 ? 429 : 403;

			confirm(FARM_TOKEN, reference, "wrong-" + attempt, "42", WRONG_CODE).andExpect(status().is(expectedStatus))
				.andExpect(jsonPath("$.remainingAttempts").value(5 - attempt));
		}

		confirm(FARM_TOKEN, reference, "correct-after-lock", "42", CODE).andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.code").value("ONE_WON_ATTEMPTS_EXCEEDED"));

		OneWonVerification saved = verification(reference);

		assertThat(saved.getStatus()).isEqualTo(Status.LOCKED);
		assertThat(saved.getFailedAttempts()).isEqualTo(5);
		assertThat(links.count()).isZero();
		assertThat(balance(destination)).isEqualTo(1L);
	}

	@Test
	@DisplayName("만료된 인증은 410을 반환하고 만료 상태를 DB에 저장한다")
	void persistsExpiredStatus() throws Exception {
		String reference = startReference();
		OneWonVerification existing = verification(reference);

		ReflectionTestUtils.setField(existing, "createdAt", nowUtc().minusMinutes(10));
		ReflectionTestUtils.setField(existing, "expiresAt", nowUtc().minusMinutes(1));
		verifications.saveAndFlush(existing);

		confirm(FARM_TOKEN, reference, "expired-confirm", "42", CODE).andExpect(status().isGone())
			.andExpect(jsonPath("$.code").value("ONE_WON_EXPIRED"));

		assertThat(verification(reference).getStatus()).isEqualTo(Status.EXPIRED);
		assertThat(verification(reference).getFailedAttempts()).isZero();
		assertThat(links.count()).isZero();
	}

	@Test
	@DisplayName("확인 요청 재시도는 같은 결과와 연결을 유지하고 입금 이벤트를 추가하지 않는다")
	void replaysSuccessfulConfirmation() throws Exception {
		String reference = startReference();

		OutboxEvent original = events.findAll().getFirst();
		String originalRef = original.getEventRef();
		String originalPayload = original.getPayload();

		MvcResult first = confirm(FARM_TOKEN, reference, "confirm-1", "42", CODE).andExpect(status().isOk())
			.andReturn();

		MvcResult second = confirm(FARM_TOKEN, reference, "confirm-1", "42", CODE).andExpect(status().isOk())
			.andReturn();

		assertSameJson(first, second);
		assertThat(links.count()).isEqualTo(1L);
		assertThat(requests.count()).isEqualTo(2L);

		confirm(FARM_TOKEN, reference, "another-confirm", "42", CODE).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ONE_WON_ALREADY_VERIFIED"));

		assertThat(links.count()).isEqualTo(1L);

		assertOneWonTransactionAndEntries();

		OutboxEvent afterConfirmation = events.findAll().getFirst();

		assertThat(afterConfirmation.getEventRef()).isEqualTo(originalRef);
		assertThat(afterConfirmation.getPayload()).isEqualTo(originalPayload);
	}

	@ParameterizedTest
	@ValueSource(strings = {"service", "member"})
	@DisplayName("다른 서비스나 회원은 인증 요청을 확인할 수 없다")
	void rejectsDifferentServiceOrMember(String changed) throws Exception {
		String reference = startReference();

		String token = changed.equals("service") ? INSURANCE_TOKEN : FARM_TOKEN;
		String memberId = changed.equals("member") ? "43" : "42";

		confirm(token, reference, "foreign-confirm", memberId, CODE).andExpect(status().isNotFound());

		assertThat(verification(reference).getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification(reference).getFailedAttempts()).isZero();
		assertThat(links.count()).isZero();
		assertThat(requests.count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("다른 고객의 계좌로 인증 입금을 요청할 수 없다")
	void rejectsAccountOwnedByAnotherCustomer() throws Exception {
		BankCustomer other = saveIndividual("otheruser", "0000000000001");

		accounts.saveAndFlush(newAccount(other, "1002987654321"));

		startRequest(FARM_TOKEN, "start-other-account", body("1002987654321")).andExpect(status().isNotFound());

		assertNoStartRecords();
		assertThat(balance(source)).isEqualTo(100L);
		assertThat(balance(destination)).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing", "invalid"})
	@DisplayName("서버 토큰 누락·불일치는 입금 전에 차단한다")
	void rejectsInvalidServerAuthentication(String invalidCase) throws Exception {
		MockHttpServletRequestBuilder request = post(API).header("Idempotency-Key", "start-1")
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(ACCOUNT_NUMBER));

		if (invalidCase.equals("invalid")) {
			request.header("Authorization", "Bearer invalid-token");
		}

		mvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		assertNoStartRecords();
		assertThat(balance(source)).isEqualTo(100L);
	}

	@Test
	@DisplayName("요청 키가 없으면 400이며 입금하지 않는다")
	void rejectsMissingRequestKey() throws Exception {
		mvc.perform(post(API).header("Authorization", "Bearer " + FARM_TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body(ACCOUNT_NUMBER)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertNoStartRecords();
	}

	@Test
	@DisplayName("인증번호 형식 오류는 입력 실패 횟수로 계산하지 않는다")
	void rejectsMalformedCodeWithoutCountingAttempt() throws Exception {
		String reference = startReference();

		confirm(FARM_TOKEN, reference, "invalid-code-format", "42", "123").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertThat(verification(reference).getFailedAttempts()).isZero();
		assertThat(requests.count()).isEqualTo(1L);
		assertThat(links.count()).isZero();
	}

	@Test
	@DisplayName("인증 재원이 부족하면 입금·거래·요청·이벤트를 남기지 않는다")
	void rejectsInsufficientFunds() throws Exception {
		source.debit(100L);
		accounts.saveAndFlush(source);

		start("start-no-funds").andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("ONE_WON_UNAVAILABLE"));

		assertNoStartRecords();
		assertThat(balance(source)).isZero();
		assertThat(balance(destination)).isZero();
	}

	@Test
	@DisplayName("원장 저장 실패 시 잔액·거래·인증 요청·outbox를 모두 롤백한다")
	void rollsBackStartOnEntryFailure() throws Exception {
		doThrow(new IllegalStateException("테스트 원장 저장 실패")).when(entries).saveAllAndFlush(anyList());

		start("start-entry-failure").andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertNoStartRecords();
		assertThat(balance(source)).isEqualTo(100L);
		assertThat(balance(destination)).isZero();
	}

	@Test
	@DisplayName("outbox 저장 실패 시 잔액·거래·원장·인증 요청을 모두 롤백한다")
	void rollsBackStartOnOutboxFailure() throws Exception {
		doThrow(new IllegalStateException("테스트 outbox 저장 실패")).when(events).saveAndFlush(any(OutboxEvent.class));

		start("start-outbox-failure").andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertNoStartRecords();
		assertThat(balance(source)).isEqualTo(100L);
		assertThat(balance(destination)).isZero();
	}

	@Test
	@DisplayName("outbox가 실제 저장된 후 실패해도 입금과 이벤트를 모두 롤백한다")
	void rollsBackStartAfterOutboxInsert() throws Exception {
		TransactionOutboxService outboxSpy = AopTestUtils.getUltimateTargetObject(outboxService);

		doAnswer(invocation -> {
			OutboxEvent saved = (OutboxEvent)invocation.callRealMethod();

			assertThat(saved.getId()).isNotNull();

			throw new IllegalStateException("테스트 outbox 저장 후 실패");
		}).when(outboxSpy).recordSucceeded(any(BankTransaction.class));

		start("start-after-outbox-failure").andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertNoStartRecords();
		assertThat(balance(source)).isEqualTo(100L);
		assertThat(balance(destination)).isZero();
	}

	@Test
	@DisplayName("시작 응답 저장 실패 시 잔액·거래·원장·인증 요청·outbox를 롤백한다")
	void rollsBackStartOnSerializationFailure() throws Exception {
		doThrow(new IllegalStateException("테스트 시작 응답 직렬화 실패")).when(objectMapper)
			.writeValueAsString(any(OneWonStartResponse.class));

		start("start-serialization-failure").andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertNoStartRecords();
		assertThat(balance(source)).isEqualTo(100L);
		assertThat(balance(destination)).isZero();
	}

	@Test
	@DisplayName("확인 응답 저장 실패 시 연결과 인증 완료를 롤백하고 기존 입금 이벤트는 유지한다")
	void rollsBackConfirmationOnSerializationFailure() throws Exception {
		String reference = startReference();

		OutboxEvent original = events.findAll().getFirst();
		String originalRef = original.getEventRef();
		String originalPayload = original.getPayload();

		doThrow(new IllegalStateException("테스트 확인 응답 직렬화 실패")).when(objectMapper)
			.writeValueAsString(any(OneWonConfirmResponse.class));

		confirm(FARM_TOKEN, reference, "confirm-serialization-failure", "42", CODE).andExpect(
			status().isInternalServerError()).andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		OneWonVerification saved = verification(reference);

		assertThat(saved.getStatus()).isEqualTo(Status.PENDING);
		assertThat(saved.getLinkId()).isNull();
		assertThat(saved.getVerifiedAt()).isNull();
		assertThat(links.count()).isZero();

		// 이전에 커밋된 시작 요청과 입금·원장·이벤트는 유지된다.
		assertThat(requests.count()).isEqualTo(1L);
		assertOneWonTransactionAndEntries();

		assertThat(balance(source)).isEqualTo(99L);
		assertThat(balance(destination)).isEqualTo(1L);

		OutboxEvent remaining = events.findAll().getFirst();

		assertThat(remaining.getEventRef()).isEqualTo(originalRef);
		assertThat(remaining.getPayload()).isEqualTo(originalPayload);
	}

	@Test
	@DisplayName("동시 시작 재시도는 인증·입금·이벤트를 각각 한 건만 생성한다")
	void handlesConcurrentStartRetries() throws Exception {
		List<MvcResult> results = runConcurrently(() -> start("concurrent-start").andReturn());

		for (MvcResult result : results) {
			assertThat(result.getResponse().getStatus()).isEqualTo(201);
		}

		assertSameJson(results.getFirst(), results.getLast());

		assertThat(verifications.count()).isEqualTo(1L);
		assertThat(requests.count()).isEqualTo(1L);
		assertThat(balance(source)).isEqualTo(99L);
		assertThat(balance(destination)).isEqualTo(1L);

		assertOneWonTransactionAndEntries();
	}

	@Test
	@DisplayName("동시 확인 재시도는 회원 연결 한 건을 유지하고 입금 이벤트를 추가하지 않는다")
	void handlesConcurrentConfirmationRetries() throws Exception {
		String reference = startReference();

		List<MvcResult> results = runConcurrently(
			() -> confirm(FARM_TOKEN, reference, "concurrent-confirm", "42", CODE).andReturn());

		for (MvcResult result : results) {
			assertThat(result.getResponse().getStatus()).isEqualTo(200);
		}

		assertSameJson(results.getFirst(), results.getLast());

		assertThat(links.count()).isEqualTo(1L);
		assertThat(requests.count()).isEqualTo(2L);
		assertThat(verification(reference).getStatus()).isEqualTo(Status.VERIFIED);

		assertOneWonTransactionAndEntries();
	}

	@Test
	@DisplayName("복구 API는 만료 시각에 확인 없이 인증을 종료하고 실패 횟수·잔액·원장을 변경하지 않는다")
	void resolvesExpiredPendingVerification() throws Exception {
		String reference = startReference();
		OneWonVerification before = verification(reference);
		doReturn(before.getExpiresAt().toInstant(ZoneOffset.UTC)).when(clock).instant();
		mvc.perform(post(API + "/{verificationRef}/resolve", reference)
			.header("Authorization", "Bearer " + FARM_TOKEN).contentType(MediaType.APPLICATION_JSON)
			.content("{\"externalMemberId\":\"42\"}"))
			.andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.status").value("EXPIRED"))
			.andExpect(jsonPath("$.confirmation").isEmpty());
		assertThat(verification(reference).getStatus()).isEqualTo(Status.EXPIRED);
		assertThat(verification(reference).getFailedAttempts()).isZero();
		assertThat(balance(source)).isEqualTo(99L);
		assertThat(balance(destination)).isEqualTo(1L);
		assertOneWonTransactionAndEntries();
		confirm(FARM_TOKEN, reference, "late-confirm", "42", CODE).andExpect(status().isGone());
	}

	@Test
	@DisplayName("복구 API는 만료 시각 이후에도 기존 성공 결과를 코드 없이 반환하고 중복 입금하지 않는다")
	void recoversConfirmedResultAfterExpiry() throws Exception {
		String reference = startReference();
		confirm(FARM_TOKEN, reference, "confirm-before-response-loss", "42", CODE).andExpect(status().isOk());
		OneWonVerification completed = verification(reference);
		doReturn(completed.getExpiresAt().plusSeconds(1).toInstant(ZoneOffset.UTC)).when(clock).instant();
		for (int index = 0; index < 2; index++) {
			mvc.perform(post(API + "/{verificationRef}/resolve", reference)
				.header("Authorization", "Bearer " + FARM_TOKEN).contentType(MediaType.APPLICATION_JSON)
				.content("{\"externalMemberId\":\"42\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VERIFIED"))
				.andExpect(jsonPath("$.confirmation.linkId").value(completed.getLinkId()))
				.andExpect(jsonPath("$.confirmation.accountRef").value(destination.getAccountRef()));
		}
		assertThat(verification(reference).getVersion()).isEqualTo(completed.getVersion());
		assertThat(verification(reference).getFailedAttempts()).isZero();
		assertThat(links.count()).isEqualTo(1L);
		assertOneWonTransactionAndEntries();
	}

	@ParameterizedTest
	@ValueSource(strings = {"OTHER_SERVICE", "OTHER_MEMBER", "NO_TOKEN"})
	@DisplayName("다른 서비스·회원과 비인증 호출자는 인증 복구 결과를 조회하거나 변경할 수 없다")
	void isolatesRecoveryCaller(String caller) throws Exception {
		String reference = startReference();
		String token = caller.equals("OTHER_SERVICE") ? INSURANCE_TOKEN : FARM_TOKEN;
		MockHttpServletRequestBuilder request = post(API + "/{verificationRef}/resolve", reference)
			.contentType(MediaType.APPLICATION_JSON).content(caller.equals("OTHER_MEMBER")
				? "{\"externalMemberId\":\"43\"}" : "{\"externalMemberId\":\"42\"}");
		if (!caller.equals("NO_TOKEN")) request.header("Authorization", "Bearer " + token);
		mvc.perform(request).andExpect(status().is(caller.equals("NO_TOKEN") ? 401 : 404));
		assertThat(verification(reference).getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification(reference).getFailedAttempts()).isZero();
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("인증 확인과 만료 정리가 경합하면 먼저 잠근 트랜잭션의 최종 상태를 따른다")
	void serializesConfirmationAndExpiryRecovery(boolean confirmationFirst) throws Exception {
		String reference = startReference();
		java.time.Instant expires = verification(reference).getExpiresAt().toInstant(ZoneOffset.UTC);
		CountDownLatch firstLocked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		org.mockito.stubbing.Answer<Object> pauseBeforeCommit = invocation -> {
			Object response = invocation.callRealMethod();
			firstLocked.countDown();
			if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("테스트 잠금 해제 시간 초과");
			return response;
		};
		if (confirmationFirst) {
			OneWonConfirmProcessor target = AopTestUtils.getUltimateTargetObject(confirmProcessor);
			doAnswer(pauseBeforeCommit).when(target).confirm(any(), eq(reference), eq("42"), anyLong(), anyLong(), anyString());
		} else {
			doReturn(expires).when(clock).instant();
			OneWonRecoveryService target = AopTestUtils.getUltimateTargetObject(recoveryService);
			doAnswer(pauseBeforeCommit).when(target).recover(ServiceCode.FARM, reference, "42");
		}
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Callable<MvcResult> resolve = () -> mvc.perform(post(API + "/{verificationRef}/resolve", reference)
				.header("Authorization", "Bearer " + FARM_TOKEN).contentType(MediaType.APPLICATION_JSON)
				.content("{\"externalMemberId\":\"42\"}")).andReturn();
			Callable<MvcResult> confirm = () -> confirm(FARM_TOKEN, reference, "confirmation-racing-expiry", "42", CODE).andReturn();
			Future<MvcResult> first = executor.submit(confirmationFirst ? confirm : resolve);
			assertThat(firstLocked.await(10, TimeUnit.SECONDS)).isTrue();
			doReturn(expires).when(clock).instant();
			Future<MvcResult> second = executor.submit(confirmationFirst ? resolve : confirm);
			assertThatThrownBy(() -> second.get(200, TimeUnit.MILLISECONDS))
				.isInstanceOf(java.util.concurrent.TimeoutException.class);
			release.countDown();
			assertThat(first.get(15, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(200);
			MvcResult secondResponse = second.get(15, TimeUnit.SECONDS);
			assertThat(secondResponse.getResponse().getStatus()).isEqualTo(confirmationFirst ? 200 : 410);
			assertThat(verification(reference).getStatus()).isEqualTo(confirmationFirst ? Status.VERIFIED : Status.EXPIRED);
			assertThat(verification(reference).getFailedAttempts()).isZero();
			assertThat(links.count()).isEqualTo(confirmationFirst ? 1L : 0L);
			assertOneWonTransactionAndEntries();
		} finally {
			release.countDown();
			executor.shutdownNow();
		}
	}

	private ResultActions start(String key) throws Exception {
		return startRequest(FARM_TOKEN, key, body(ACCOUNT_NUMBER));
	}

	private ResultActions startRequest(String token, String key, String requestBody) throws Exception {
		return mvc.perform(post(API).header("Authorization", "Bearer " + token)
			.header("Idempotency-Key", key)
			.contentType(MediaType.APPLICATION_JSON)
			.content(requestBody));
	}

	private String startReference() throws Exception {
		return reference(start("start-1").andExpect(status().isCreated()).andReturn());
	}

	private String reference(MvcResult result) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), "$.verificationRef");
	}

	private ResultActions confirm(String token, String reference, String key, String externalMemberId,
		String code) throws Exception {
		return mvc.perform(
			post(API + "/{verificationRef}/confirm", reference).header("Authorization", "Bearer " + token)
				.header("Idempotency-Key", key)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{
					  "externalMemberId": "%s",
					  "code": "%s"
					}
					""".formatted(externalMemberId, code)));
	}

	private OneWonVerification verification(String reference) {
		return verifications.findAll()
			.stream()
			.filter(row -> row.getVerificationRef().equals(reference))
			.findFirst()
			.orElseThrow();
	}

	private long balance(BankAccount account) {
		return accounts.findById(account.getId()).orElseThrow().getBalance();
	}

	private void assertOneWonTransactionAndEntries() {
		assertThat(transactions.count()).isEqualTo(1L);

		BankTransaction transaction = transactions.findAll().getFirst();

		assertThat(transaction.getStatus()).isEqualTo(BankTransaction.Status.SUCCEEDED);
		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.ONE_WON_VERIFICATION);
		assertThat(transaction.getSourceAccountId()).isEqualTo(source.getId());
		assertThat(transaction.getDestinationAccountId()).isEqualTo(destination.getId());
		assertThat(transaction.getAmount()).isEqualTo(1L);
		assertThat(transaction.getDepositorName()).isEqualTo("원뱅킹" + CODE);

		List<BankEntry> recorded = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId());

		assertThat(recorded).hasSize(2);
		assertThat(recorded).extracting(BankEntry::getAccountId).containsExactly(source.getId(), destination.getId());
		assertThat(recorded).extracting(BankEntry::getAmountSigned).containsExactly(-1L, 1L);

		assertThat(events.count()).isEqualTo(1L);
		assertEvent(transaction);
	}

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

		assertThat(payload.schemaVersion()).isEqualTo(1);
		assertThat(payload.eventRef()).isEqualTo(event.getEventRef());
		assertThat(payload.eventType()).isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(payload.clientService()).isEqualTo(transaction.getClientService());
		assertThat(payload.transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(payload.transactionType()).isEqualTo(TransactionType.ONE_WON_VERIFICATION);
		assertThat(payload.businessReference()).isEqualTo(transaction.getBusinessReference());
		assertThat(payload.sourceAccountRef()).isEqualTo(source.getAccountRef());
		assertThat(payload.destinationAccountRef()).isEqualTo(destination.getAccountRef());
		assertThat(payload.amount()).isEqualTo(1L);
		assertThat(payload.currency()).isEqualTo("KRW");
		assertThat(payload.status()).isEqualTo(BankTransaction.Status.SUCCEEDED);

		// 인증번호와 입금자명은 외부 전달 이벤트에 포함하지 않는다.
		assertThat(objectMapper.readTree(event.getPayload()).has("code")).isFalse();
		assertThat(objectMapper.readTree(event.getPayload()).has("codeHmac")).isFalse();
		assertThat(objectMapper.readTree(event.getPayload()).has("depositorName")).isFalse();

		// DTO 변환 시 시간대 보정의 영향을 피하고 저장된 JSON을 직접 검증한다.
		String occurredAtText = JsonPath.read(event.getPayload(), "$.occurredAt");
		String completedAtText = JsonPath.read(event.getPayload(), "$.completedAt");

		OffsetDateTime occurredAt = OffsetDateTime.parse(occurredAtText);
		OffsetDateTime completedAt = OffsetDateTime.parse(completedAtText);

		assertThat(occurredAt).isEqualTo(completedAt);
		assertThat(occurredAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(transaction.getCompletedAt().toInstant(ZoneOffset.UTC));
	}

	private void assertNoStartRecords() {
		assertThat(verifications.count()).isZero();
		assertThat(transactions.count()).isZero();
		assertThat(entries.count()).isZero();
		assertThat(events.count()).isZero();
		assertThat(requests.count()).isZero();
		assertThat(links.count()).isZero();
	}

	private void assertSameJson(MvcResult first, MvcResult second) throws Exception {
		assertThat(objectMapper.readTree(first.getResponse().getContentAsString())).isEqualTo(
			objectMapper.readTree(second.getResponse().getContentAsString()));
	}

	private List<MvcResult> runConcurrently(Callable<MvcResult> action) throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Callable<MvcResult> synchronizedAction = () -> {
				ready.countDown();

				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("테스트 시작 대기 초과");
				}

				return action.call();
			};

			Future<MvcResult> first = executor.submit(synchronizedAction);
			Future<MvcResult> second = executor.submit(synchronizedAction);

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
		} finally {
			start.countDown();
			executor.shutdownNow();

			assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
		}
	}

	private BankCustomer saveIndividual(String loginId, String identityNumber) {
		LocalDateTime createdAt = nowUtc().minusDays(1);

		BankCustomer saved = new BankCustomer(loginId, encoder.encode(PASSWORD), NAME, PHONE, NationalityType.DOMESTIC,
			createdAt);

		saved.registerIdentity(identityCrypto.encrypt(saved.getCustomerRef(), saved.getIdentityType(), identityNumber),
			identityCrypto.fingerprint(saved.getIdentityType(), identityNumber), createdAt);

		return customers.saveAndFlush(saved);
	}

	private BankAccount newAccount(BankCustomer owner, String number) {
		return BankAccount.openCustomerAccount(owner.getId(), "020", accountCrypto.encrypt("020", number),
			accountCrypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private String body(String accountNumber) {
		return """
			{
			  "externalMemberId": "42",
			  "name": "%s",
			  "nationalityType": "DOMESTIC",
			  "phone": "%s",
			  "identityNumber": "000000-0000000",
			  "bankCode": "020",
			  "accountNumber": "%s"
			}
			""".formatted(NAME, PHONE, accountNumber);
	}
}