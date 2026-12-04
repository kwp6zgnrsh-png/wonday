package com.wonday.wonbankapi.notification;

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
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.notification.entity.BankNotification;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;
import com.wonday.wonbankapi.notification.service.BankNotificationCreationService;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("본인 알림 API 통합 테스트")
class BankNotificationIntegrationTest {

	private static final String URL = "/api/notifications";
	private static final String PASSWORD = "TestPassword123!";

	private static final String SOURCE_LOGIN = "notifyfrom";
	private static final String DESTINATION_LOGIN = "notifyto";
	private static final String EMPTY_LOGIN = "notifyempty";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_notification_api_test");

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

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");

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
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private OutboxEventRepository events;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private BankNotificationCreationService creationService;

	@Autowired
	private TransactionOutboxService outboxService;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private Clock clock;

	@MockitoSpyBean
	private BankNotificationRepository notifications;

	private Long sourceCustomerId;
	private Long destinationCustomerId;
	private Long sourceAccountId;
	private Long destinationAccountId;

	private String sourceAccountRef;
	private String destinationAccountRef;

	@BeforeEach
	void setUp() {
		notifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer sourceCustomer = createCustomer(SOURCE_LOGIN);
		BankCustomer destinationCustomer = createCustomer(DESTINATION_LOGIN);
		createCustomer(EMPTY_LOGIN);

		sourceCustomerId = sourceCustomer.getId();
		destinationCustomerId = destinationCustomer.getId();

		BankAccount source = createAccount(sourceCustomerId, "1002000000001");

		// 테스트 전용 초기 잔액이다.
		source.credit(100_000L);
		source = accounts.saveAndFlush(source);

		BankAccount destination = accounts.saveAndFlush(createAccount(destinationCustomerId, "1002000000002"));

		sourceAccountId = source.getId();
		sourceAccountRef = source.getAccountRef();
		destinationAccountId = destination.getId();
		destinationAccountRef = destination.getAccountRef();
	}

	@AfterEach
	void verifiesFinancialRecords() {
		long transactionCount = transactions.count();

		assertThat(accounts.findById(sourceAccountId).orElseThrow().getBalance()).isEqualTo(
			100_000L - transactionCount * 1_000L);

		assertThat(accounts.findById(destinationAccountId).orElseThrow().getBalance()).isEqualTo(
			transactionCount * 1_000L);

		assertThat(entries.count()).isEqualTo(transactionCount * 2);
		assertThat(events.count()).isEqualTo(transactionCount);
		assertThat(requests.count()).isZero();

		assertThat(transactions.findAll()).allSatisfy(
			transaction -> assertThat(transaction.getStatus()).isEqualTo(BankTransaction.Status.SUCCEEDED));

		assertThat(events.findAll()).allSatisfy(
			event -> assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING));
	}

	@Test
	@DisplayName("각 고객은 본인 계좌의 입출금 알림만 조회한다")
	void isolatesNotificationsByCustomer() throws Exception {
		Long eventId = createTransferAndNotifications();

		BankNotification sourceNotification = notificationFor(eventId, sourceCustomerId);

		BankNotification destinationNotification = notificationFor(eventId, destinationCustomerId);

		AuthState sourceAuth = login(SOURCE_LOGIN);
		AuthState destinationAuth = login(DESTINATION_LOGIN);

		MvcResult sourceResult = mockMvc.perform(get(URL).session(sourceAuth.session()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.notifications").isArray())
			.andExpect(jsonPath("$.notifications.length()").value(1))
			.andExpect(jsonPath("$.notifications[0].notificationRef").value(sourceNotification.getNotificationRef()))
			.andExpect(jsonPath("$.notifications[0].accountRef").value(sourceAccountRef))
			.andExpect(jsonPath("$.notifications[0].amountSigned").value(-1000))
			.andExpect(jsonPath("$.notifications[0].transactionType").value("TRANSFER"))
			.andExpect(jsonPath("$.notifications[0].currency").value("KRW"))
			.andExpect(jsonPath("$.notifications[0].depositorName").doesNotExist())
			.andExpect(jsonPath("$.hasNext").value(false))
			.andReturn();

		mockMvc.perform(get(URL).session(destinationAuth.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.notifications.length()").value(1))
			.andExpect(
				jsonPath("$.notifications[0].notificationRef").value(destinationNotification.getNotificationRef()))
			.andExpect(jsonPath("$.notifications[0].accountRef").value(destinationAccountRef))
			.andExpect(jsonPath("$.notifications[0].amountSigned").value(1000));

		String createdAt = readString(sourceResult, "$.notifications[0].createdAt");

		String recordedAt = readString(sourceResult, "$.notifications[0].recordedAt");

		assertThat(OffsetDateTime.parse(createdAt).getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(OffsetDateTime.parse(recordedAt).getOffset()).isEqualTo(ZoneOffset.ofHours(9));
	}

	@Test
	@DisplayName("알림이 없는 고객에게 빈 배열과 미읽음 0건을 반환한다")
	void returnsEmptyArrayForCustomerWithoutNotifications() throws Exception {
		createTransferAndNotifications();

		AuthState auth = login(EMPTY_LOGIN);

		mockMvc.perform(get(URL).session(auth.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.notifications").isArray())
			.andExpect(jsonPath("$.notifications").isEmpty())
			.andExpect(jsonPath("$.hasNext").value(false));

		mockMvc.perform(get(URL + "/unread-count").session(auth.session()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.unreadCount").value(0));
	}

	@Test
	@DisplayName("알림을 ID 내림차순으로 조회하고 커서로 다음 페이지를 조회한다")
	void paginatesWithoutRepeatingNotifications() throws Exception {
		createTransferAndNotifications();
		createTransferAndNotifications();
		createTransferAndNotifications();

		List<BankNotification> expected = notifications.findAll()
			.stream()
			.filter(notification -> notification.getCustomerId().equals(sourceCustomerId))
			.sorted(Comparator.comparing(BankNotification::getId).reversed())
			.toList();

		AuthState auth = login(SOURCE_LOGIN);

		MvcResult firstPage = mockMvc.perform(get(URL).session(auth.session()).param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.notifications.length()").value(2))
			.andExpect(jsonPath("$.notifications[0].notificationRef").value(expected.get(0).getNotificationRef()))
			.andExpect(jsonPath("$.notifications[1].notificationRef").value(expected.get(1).getNotificationRef()))
			.andExpect(jsonPath("$.hasNext").value(true))
			.andReturn();

		Number cursor = JsonPath.read(firstPage.getResponse().getContentAsString(), "$.nextCursor");

		assertThat(cursor.longValue()).isEqualTo(expected.get(1).getId());

		mockMvc.perform(
				get(URL).session(auth.session()).param("size", "2").param("cursor", Long.toString(cursor.longValue())))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.notifications.length()").value(1))
			.andExpect(jsonPath("$.notifications[0].notificationRef").value(expected.get(2).getNotificationRef()))
			.andExpect(jsonPath("$.hasNext").value(false));
	}

	@Test
	@DisplayName("읽음 처리 후 미읽음 목록과 건수에서 해당 알림을 제외한다")
	void filtersReadNotifications() throws Exception {
		Long firstEventId = createTransferAndNotifications();
		Long secondEventId = createTransferAndNotifications();

		BankNotification first = notificationFor(firstEventId, sourceCustomerId);

		BankNotification second = notificationFor(secondEventId, sourceCustomerId);

		AuthState auth = login(SOURCE_LOGIN);

		mockMvc.perform(read(auth, first.getNotificationRef())).andExpect(status().isOk());

		mockMvc.perform(get(URL + "/unread-count").session(auth.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.unreadCount").value(1));

		mockMvc.perform(get(URL).session(auth.session()).param("unreadOnly", "true"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.notifications.length()").value(1))
			.andExpect(jsonPath("$.notifications[0].notificationRef").value(second.getNotificationRef()));

		mockMvc.perform(get(URL).session(auth.session()).param("unreadOnly", "false"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.notifications.length()").value(2));
	}

	@Test
	@DisplayName("읽음 처리를 반복해도 동일한 최초 읽음 시각을 반환한다")
	void repeatedReadPreservesFirstTime() throws Exception {
		Long eventId = createTransferAndNotifications();
		BankNotification notification = notificationFor(eventId, sourceCustomerId);

		AuthState auth = login(SOURCE_LOGIN);

		MvcResult first = mockMvc.perform(read(auth, notification.getNotificationRef()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.notificationRef").value(notification.getNotificationRef()))
			.andReturn();

		MvcResult second = mockMvc.perform(read(auth, notification.getNotificationRef()))
			.andExpect(status().isOk())
			.andReturn();

		assertSameJson(first, second);

		OffsetDateTime readAt = OffsetDateTime.parse(readString(first, "$.readAt"));

		assertThat(readAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		BankNotification stored = notifications.findById(notification.getId()).orElseThrow();

		assertThat(stored.getReadAt()).isNotNull();
		assertThat(readAt.toInstant()).isEqualTo(stored.getReadAt().toInstant(ZoneOffset.UTC));

		assertThat(notifications.countByCustomerIdAndReadAtIsNull(sourceCustomerId)).isZero();

		// 상대방의 알림은 읽음 처리되지 않는다.
		assertThat(notifications.countByCustomerIdAndReadAtIsNull(destinationCustomerId)).isEqualTo(1L);
	}

	@Test
	@DisplayName("타인 알림과 존재하지 않는 알림의 읽음 요청은 동일한 404를 반환한다")
	void hidesForeignNotificationExistence() throws Exception {
		Long eventId = createTransferAndNotifications();

		BankNotification foreign = notificationFor(eventId, destinationCustomerId);

		AuthState auth = login(SOURCE_LOGIN);

		MvcResult foreignResult = mockMvc.perform(read(auth, foreign.getNotificationRef()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
			.andReturn();

		MvcResult missingResult = mockMvc.perform(read(auth, UUID.randomUUID().toString()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
			.andReturn();

		assertSameJson(foreignResult, missingResult);

		assertThat(notifications.findById(foreign.getId()).orElseThrow().getReadAt()).isNull();
	}

	@Test
	@DisplayName("비로그인 목록·건수·읽음 요청은 CSRF 토큰 없이도 401로 거절한다")
	void rejectsAnonymousRequests() throws Exception {
		Long eventId = createTransferAndNotifications();

		BankNotification notification = notificationFor(eventId, sourceCustomerId);

		mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());

		mockMvc.perform(get(URL + "/unread-count")).andExpect(status().isUnauthorized());

		mockMvc.perform(post(URL + "/{notificationRef}/read", notification.getNotificationRef()))
			.andExpect(status().isUnauthorized());

		assertThat(notifications.findById(notification.getId()).orElseThrow().getReadAt()).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing", "invalid"})
	@DisplayName("로그인 고객도 CSRF 토큰이 없거나 틀리면 읽음 처리할 수 없다")
	void rejectsInvalidCsrf(String invalidCase) throws Exception {
		Long eventId = createTransferAndNotifications();

		BankNotification notification = notificationFor(eventId, sourceCustomerId);

		AuthState auth = login(SOURCE_LOGIN);

		MockHttpServletRequestBuilder request = post(URL + "/{notificationRef}/read",
			notification.getNotificationRef()).session(auth.session());

		if (invalidCase.equals("invalid")) {
			request.header(auth.headerName(), "invalid-token");
		}

		mockMvc.perform(request).andExpect(status().isForbidden());

		assertThat(notifications.findById(notification.getId()).orElseThrow().getReadAt()).isNull();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("로그인 후 정지·탈퇴한 고객은 기존 세션으로도 알림 기능을 사용할 수 없다")
	void rejectsInactiveCustomerWithExistingSession(CustomerStatus status) throws Exception {

		Long eventId = createTransferAndNotifications();

		BankNotification notification = notificationFor(eventId, sourceCustomerId);

		AuthState auth = login(SOURCE_LOGIN);

		BankCustomer customer = customers.findById(sourceCustomerId).orElseThrow();

		ReflectionTestUtils.setField(customer, "status", status);
		customers.saveAndFlush(customer);

		mockMvc.perform(get(URL).session(auth.session()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		mockMvc.perform(get(URL + "/unread-count").session(auth.session()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		mockMvc.perform(read(auth, notification.getNotificationRef()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		assertThat(notifications.findById(notification.getId()).orElseThrow().getReadAt()).isNull();
	}

	@ParameterizedTest
	@MethodSource("invalidParameters")
	@DisplayName("잘못된 조회 커서·개수·미읽음 필터는 400으로 거절한다")
	void rejectsInvalidQueryParameter(String name, String value) throws Exception {
		AuthState auth = login(SOURCE_LOGIN);

		mockMvc.perform(get(URL).session(auth.session()).param(name, value))
			.andExpect(status().isBadRequest())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"invalid", "1-1-1-1-1"})
	@DisplayName("잘못된 알림 UUID는 읽음 처리 전에 400으로 거절한다")
	void rejectsInvalidNotificationReference(String reference) throws Exception {
		AuthState auth = login(SOURCE_LOGIN);

		mockMvc.perform(read(auth, reference))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	@DisplayName("동시에 읽음 처리해도 두 요청이 동일한 최초 읽음 시각을 반환한다")
	void concurrentReadPreservesFirstTime() throws Exception {
		Long eventId = createTransferAndNotifications();

		BankNotification notification = notificationFor(eventId, sourceCustomerId);

		AuthState auth = login(SOURCE_LOGIN);

		List<MvcResult> results = concurrently(
			() -> mockMvc.perform(read(auth, notification.getNotificationRef())).andReturn());

		for (MvcResult result : results) {
			assertThat(result.getResponse().getStatus()).isEqualTo(200);
		}

		assertSameJson(results.getFirst(), results.getLast());

		OffsetDateTime returnedReadAt = OffsetDateTime.parse(readString(results.getFirst(), "$.readAt"));

		BankNotification stored = notifications.findById(notification.getId()).orElseThrow();

		assertThat(stored.getReadAt()).isNotNull();
		assertThat(returnedReadAt.toInstant()).isEqualTo(stored.getReadAt().toInstant(ZoneOffset.UTC));
	}

	@Test
	@DisplayName("읽음 저장 실패 시 DB의 미읽음 상태를 유지한다")
	void readFailureRollsBackState() throws Exception {
		Long eventId = createTransferAndNotifications();

		BankNotification notification = notificationFor(eventId, sourceCustomerId);

		AuthState auth = login(SOURCE_LOGIN);

		doThrow(new IllegalStateException("테스트용 읽음 저장 실패")).when(notifications)
			.saveAndFlush(any(BankNotification.class));

		mockMvc.perform(read(auth, notification.getNotificationRef()))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

		assertThat(notifications.findById(notification.getId()).orElseThrow().getReadAt()).isNull();

		assertThat(notifications.count()).isEqualTo(2L);
		assertThat(notifications.countByCustomerIdAndReadAtIsNull(sourceCustomerId)).isEqualTo(1L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/notifications", "/api/notifications/unread-count"})
	@DisplayName("로그인 고객의 미지원 Accept 헤더는 406과 no-store로 응답한다")
	void rejectsUnsupportedAccept(String path) throws Exception {
		createTransferAndNotifications();

		AuthState auth = login(SOURCE_LOGIN);

		mockMvc.perform(get(path).session(auth.session()).accept(MediaType.APPLICATION_XML))
			.andExpect(status().isNotAcceptable())
			.andExpect(header().string("Cache-Control", "no-store"));
	}

	private Long createTransferAndNotifications() {
		TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

		Long eventId = Objects.requireNonNull(transactionTemplate.execute(status -> {
			BankAccount source = accounts.findById(sourceAccountId).orElseThrow();

			BankAccount destination = accounts.findById(destinationAccountId).orElseThrow();

			LocalDateTime completedAt = nowUtc();

			BankTransaction transaction = BankTransaction.requestTransfer(UUID.randomUUID().toString(), sourceAccountId,
				destinationAccountId, 1_000L, "테스트 송금인", completedAt);

			transaction = transactions.saveAndFlush(transaction);

			source.debit(1_000L);
			destination.credit(1_000L);

			transaction.succeed(completedAt);
			transactions.saveAndFlush(transaction);

			entries.saveAllAndFlush(
				List.of(BankEntry.debit(transaction, completedAt), BankEntry.credit(transaction, completedAt)));

			return outboxService.recordSucceeded(transaction).getId();
		}));

		assertThat(creationService.createForEvent(eventId)).isEqualTo(2);

		return eventId;
	}

	private BankNotification notificationFor(Long eventId, Long customerId) {
		return notifications.findAll()
			.stream()
			.filter(notification -> notification.getOutboxEventId().equals(eventId) && notification.getCustomerId()
				.equals(customerId))
			.findFirst()
			.orElseThrow();
	}

	private BankCustomer createCustomer(String loginId) {
		return customers.saveAndFlush(
			new BankCustomer(loginId, passwordEncoder.encode(PASSWORD), "알림 테스트 고객", "01012345678",
				NationalityType.DOMESTIC, nowUtc().minusDays(1)));
	}

	private BankAccount createAccount(Long customerId, String number) {
		return BankAccount.openCustomerAccount(customerId, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));
	}

	private MockHttpServletRequestBuilder read(AuthState auth, String notificationRef) {
		return post(URL + "/{notificationRef}/read", notificationRef).session(auth.session())
			.header(auth.headerName(), auth.token());
	}

	private AuthState login(String loginId) throws Exception {
		AuthState beforeLogin = csrf(null);

		MvcResult result = mockMvc.perform(post("/api/auth/login").session(beforeLogin.session())
			.header(beforeLogin.headerName(), beforeLogin.token())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{
				  "loginId": "%s",
				  "password": "%s"
				}
				""".formatted(loginId, PASSWORD))).andExpect(status().isNoContent()).andReturn();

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

	private void assertSameJson(MvcResult first, MvcResult second) throws Exception {

		assertThat(objectMapper.readTree(first.getResponse().getContentAsString())).isEqualTo(
			objectMapper.readTree(second.getResponse().getContentAsString()));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private List<MvcResult> concurrently(Callable<MvcResult> action) throws Exception {

		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try {
			Callable<MvcResult> synchronizedAction = () -> {
				ready.countDown();

				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("알림 읽음 처리 시작 대기 시간 초과");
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
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private static Stream<Arguments> invalidParameters() {
		return Stream.of(Arguments.of("cursor", "0"), Arguments.of("cursor", "-1"), Arguments.of("cursor", "12 3"),
			Arguments.of("cursor", "0x10"), Arguments.of("cursor", "1.5"),
			Arguments.of("cursor", "9223372036854775808"), Arguments.of("size", "0"), Arguments.of("size", "101"),
			Arguments.of("size", "1 0"), Arguments.of("size", "0x10"), Arguments.of("size", "1.5"),
			Arguments.of("unreadOnly", "yes"), Arguments.of("unreadOnly", "1"), Arguments.of("unreadOnly", "TRUE"));
	}

	private record AuthState(MockHttpSession session, String headerName, String token) {
		@Override
		public String toString() {
			return "AuthState[REDACTED]";
		}
	}
}