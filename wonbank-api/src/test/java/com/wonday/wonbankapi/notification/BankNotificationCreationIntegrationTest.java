package com.wonday.wonbankapi.notification;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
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

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@DisplayName("내부 입출금 알림 생성 MySQL 통합 테스트")
class BankNotificationCreationIntegrationTest {

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName(
		"wonbank_notification_creation_test");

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
	private BankNotificationCreationService service;

	@Autowired
	private TransactionOutboxService outboxService;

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
	private AccountNumberCrypto crypto;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private Clock clock;

	@PersistenceContext
	private EntityManager entityManager;

	@MockitoSpyBean
	private BankNotificationRepository notifications;

	private Long sourceCustomerId;
	private Long destinationCustomerId;
	private Long sourceAccountId;
	private Long destinationAccountId;

	@BeforeEach
	void setUp() {
		// 이 클래스 전용 테스트 DB만 정리한다.
		// 알림이 이벤트와 원장을 참조하므로 가장 먼저 삭제한다.
		notifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer sourceCustomer = customers.saveAndFlush(
			new BankCustomer("notify-from", "test-password-hash", "출금 고객", "01012345678", NationalityType.DOMESTIC,
				nowUtc().minusDays(1)));

		BankCustomer destinationCustomer = customers.saveAndFlush(
			new BankCustomer("notify-to", "test-password-hash", "입금 고객", "01087654321", NationalityType.DOMESTIC,
				nowUtc().minusDays(1)));

		sourceCustomerId = sourceCustomer.getId();
		destinationCustomerId = destinationCustomer.getId();

		BankAccount source = createAccount(sourceCustomerId, "1002000000001");

		// 테스트 전용 초기 잔액이다.
		source.credit(10_000L);
		sourceAccountId = accounts.saveAndFlush(source).getId();

		destinationAccountId = accounts.saveAndFlush(createAccount(destinationCustomerId, "1002000000002")).getId();
	}

	@Test
	@DisplayName("완료된 이체의 출금·입금 계좌 소유자에게 미읽음 알림을 한 건씩 저장한다")
	void createsTransferNotifications() {
		Long eventId = recordTransaction(false);
		FinancialState before = financialState();

		int created = service.createForEvent(eventId);

		assertThat(created).isEqualTo(2);
		assertThat(notifications.count()).isEqualTo(2L);
		assertThat(notifications.countByCustomerIdAndReadAtIsNull(sourceCustomerId)).isEqualTo(1L);
		assertThat(notifications.countByCustomerIdAndReadAtIsNull(destinationCustomerId)).isEqualTo(1L);

		assertNotificationsMatchLedger(eventId);
		assertThat(financialState()).isEqualTo(before);
	}

	@Test
	@DisplayName("모의 자금 공급은 입금 계좌 소유자에게만 알림을 한 건 저장한다")
	void createsOnlyCreditNotificationForFunding() {
		Long eventId = recordTransaction(true);
		FinancialState before = financialState();

		int created = service.createForEvent(eventId);

		assertThat(created).isEqualTo(1);
		assertThat(notifications.count()).isEqualTo(1L);

		assertThat(notifications.findAll()).singleElement().satisfies(notification -> {
			assertThat(notification.getCustomerId()).isEqualTo(destinationCustomerId);
			assertThat(notification.getAccountId()).isEqualTo(destinationAccountId);
		});

		assertThat(notifications.countByCustomerIdAndReadAtIsNull(sourceCustomerId)).isZero();

		assertNotificationsMatchLedger(eventId);
		assertThat(financialState()).isEqualTo(before);
	}

	@Test
	@DisplayName("같은 이벤트 재처리는 기존 알림 참조값과 최초 읽음 시각을 유지한다")
	void repeatedProcessingPreservesNotifications() {
		Long eventId = recordTransaction(false);

		assertThat(service.createForEvent(eventId)).isEqualTo(2);

		List<String> originalRefs = notificationRefs();
		Long readNotificationId = notifications.findAll().getFirst().getId();
		LocalDateTime readAt = nowUtc().plusSeconds(1);

		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		transaction.executeWithoutResult(status -> {
			BankNotification notification = notifications.findById(readNotificationId).orElseThrow();

			notification.markRead(readAt);
			notifications.saveAndFlush(notification);
		});

		FinancialState before = financialState();

		int created = service.createForEvent(eventId);

		assertThat(created).isZero();
		assertThat(notifications.count()).isEqualTo(2L);
		assertThat(notificationRefs()).containsExactlyElementsOf(originalRefs);

		assertThat(notifications.findById(readNotificationId).orElseThrow().getReadAt()).isEqualTo(readAt);

		assertThat(financialState()).isEqualTo(before);
	}

	@Test
	@DisplayName("같은 이벤트를 동시에 처리해도 알림은 두 건만 생성한다")
	void concurrentProcessingCreatesNotificationsOnce() throws Exception {
		Long eventId = recordTransaction(false);
		FinancialState before = financialState();

		List<Integer> createdCounts = concurrently(() -> service.createForEvent(eventId));

		assertThat(createdCounts).containsExactlyInAnyOrder(2, 0);
		assertThat(notifications.count()).isEqualTo(2L);
		assertThat(notificationRefs()).doesNotHaveDuplicates();

		assertNotificationsMatchLedger(eventId);
		assertThat(financialState()).isEqualTo(before);
	}

	@Test
	@DisplayName("출금 알림만 저장된 상태에서는 누락된 입금 알림만 생성한다")
	void fillsMissingNotification() {
		Long eventId = recordTransaction(false);
		OutboxEvent event = events.findById(eventId).orElseThrow();

		BankEntry debit = entries.findByTransactionIdOrderByEntryNoAsc(event.getTransactionId()).getFirst();

		BankAccount source = accounts.findById(sourceAccountId).orElseThrow();

		BankNotification existing = notifications.saveAndFlush(BankNotification.create(event, debit, source, nowUtc()));

		String originalRef = existing.getNotificationRef();
		FinancialState before = financialState();

		int created = service.createForEvent(eventId);

		assertThat(created).isEqualTo(1);
		assertThat(notifications.count()).isEqualTo(2L);

		assertThat(notifications.findById(existing.getId()).orElseThrow().getNotificationRef()).isEqualTo(originalRef);

		assertNotificationsMatchLedger(eventId);
		assertThat(financialState()).isEqualTo(before);
	}

	@Test
	@DisplayName("같은 고객의 서로 다른 계좌 간 이체도 입출금 알림을 각각 생성한다")
	void createsTwoNotificationsForSameCustomer() {
		BankAccount destination = accounts.findById(destinationAccountId).orElseThrow();

		// 거래 생성 전에 두 계좌의 소유자를 동일하게 구성한다.
		ReflectionTestUtils.setField(destination, "customerId", sourceCustomerId);
		accounts.saveAndFlush(destination);

		Long eventId = recordTransaction(false);

		int created = service.createForEvent(eventId);

		assertThat(created).isEqualTo(2);
		assertThat(notifications.countByCustomerIdAndReadAtIsNull(sourceCustomerId)).isEqualTo(2L);

		assertThat(notifications.findAll()).extracting(BankNotification::getAccountId)
			.containsExactlyInAnyOrder(sourceAccountId, destinationAccountId);

		assertNotificationsMatchLedger(eventId);
	}

	@Test
	@DisplayName("알림 일부를 실제 저장한 후 실패하면 알림만 롤백하고 완료된 금융 기록은 유지한다")
	void rollsBackNotificationsWithoutReversingMoney() {
		Long eventId = recordTransaction(false);
		FinancialState before = financialState();

		IllegalStateException failure = new IllegalStateException("테스트용 알림 저장 후 실패");

		doAnswer(invocation -> {
			List<BankNotification> pending = invocation.getArgument(0);

			assertThat(pending).hasSize(2);

			// 서비스 트랜잭션 안에서 첫 알림을 실제 MySQL에 저장한다.
			BankNotification first = pending.getFirst();
			entityManager.persist(first);
			entityManager.flush();

			assertThat(first.getId()).isNotNull();

			throw failure;
		}).when(notifications).saveAllAndFlush(anyList());

		assertThatThrownBy(() -> service.createForEvent(eventId)).isSameAs(failure);

		// 알림 트랜잭션만 롤백된다.
		assertThat(notifications.count()).isZero();

		// 이미 커밋된 잔액·거래·원장·outbox는 유지된다.
		assertThat(financialState()).isEqualTo(before);
		assertThat(accounts.findById(sourceAccountId).orElseThrow().getBalance()).isEqualTo(9_000L);
		assertThat(accounts.findById(destinationAccountId).orElseThrow().getBalance()).isEqualTo(1_000L);
	}

	@Test
	@DisplayName("존재하지 않는 이벤트는 알림과 금융 기록을 변경하지 않는다")
	void rejectsMissingEventWithoutChangingState() {
		recordTransaction(false);
		FinancialState before = financialState();

		assertThatThrownBy(() -> service.createForEvent(Long.MAX_VALUE)).isInstanceOf(IllegalStateException.class);

		assertThat(notifications.count()).isZero();
		assertThat(financialState()).isEqualTo(before);
	}

	private Long recordTransaction(boolean funding) {
		TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

		return Objects.requireNonNull(transactionTemplate.execute(status -> {
			BankAccount source = accounts.findById(sourceAccountId).orElseThrow();

			BankAccount destination = accounts.findById(destinationAccountId).orElseThrow();

			LocalDateTime completedAt = nowUtc();
			String businessRef = UUID.randomUUID().toString();

			BankTransaction transaction;

			if (funding) {
				transaction = BankTransaction.requestMockFunding(businessRef, destinationAccountId, 1_000L,
					completedAt);
			} else {
				transaction = BankTransaction.requestTransfer(businessRef, sourceAccountId, destinationAccountId,
					1_000L, "테스트 송금인", completedAt);
			}

			transaction = transactions.saveAndFlush(transaction);

			if (!funding) {
				source.debit(1_000L);
			}

			destination.credit(1_000L);
			transaction.succeed(completedAt);
			transactions.saveAndFlush(transaction);

			if (funding) {
				entries.saveAndFlush(BankEntry.credit(transaction, completedAt));
			} else {
				entries.saveAllAndFlush(
					List.of(BankEntry.debit(transaction, completedAt), BankEntry.credit(transaction, completedAt)));
			}

			// 실제 outbox 생성 서비스를 사용한다.
			return outboxService.recordSucceeded(transaction).getId();
		}));
	}

	private void assertNotificationsMatchLedger(Long eventId) {
		OutboxEvent event = events.findById(eventId).orElseThrow();

		List<BankEntry> ledger = entries.findByTransactionIdOrderByEntryNoAsc(event.getTransactionId());

		for (BankEntry entry : ledger) {
			BankNotification notification = notifications.findByOutboxEventIdAndEntryId(eventId, entry.getId())
				.orElseThrow();

			BankAccount account = accounts.findById(entry.getAccountId()).orElseThrow();

			assertThat(notification.getCustomerId()).isEqualTo(account.getCustomerId());
			assertThat(notification.getAccountId()).isEqualTo(account.getId());
			assertThat(notification.getTransactionId()).isEqualTo(event.getTransactionId());
			assertThat(notification.getEntryId()).isEqualTo(entry.getId());
			assertThat(notification.getOutboxEventId()).isEqualTo(eventId);
			assertThat(notification.getCreatedAt()).isAfterOrEqualTo(event.getOccurredAt());
			assertThat(notification.getCreatedAt()).isAfterOrEqualTo(entry.getRecordedAt());
		}

		assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
	}

	private List<String> notificationRefs() {
		return notifications.findAll().stream().map(BankNotification::getNotificationRef).sorted().toList();
	}

	private FinancialState financialState() {
		BankTransaction transaction = transactions.findAll().getFirst();
		OutboxEvent event = events.findAll().getFirst();

		List<Long> amounts = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId())
			.stream()
			.map(BankEntry::getAmountSigned)
			.toList();

		return new FinancialState(accounts.findById(sourceAccountId).orElseThrow().getBalance(),
			accounts.findById(destinationAccountId).orElseThrow().getBalance(), transactions.count(), entries.count(),
			requests.count(), transaction.getTransactionRef(), transaction.getStatus(), amounts, event.getEventRef(),
			event.getPayload(), event.getStatus());
	}

	private BankAccount createAccount(Long customerId, String number) {
		return BankAccount.openCustomerAccount(customerId, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private List<Integer> concurrently(Callable<Integer> action) throws Exception {

		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try {
			Callable<Integer> synchronizedAction = () -> {
				ready.countDown();

				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("알림 동시 처리 시작 대기 시간 초과");
				}

				return action.call();
			};

			Future<Integer> first = executor.submit(synchronizedAction);
			Future<Integer> second = executor.submit(synchronizedAction);

			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
		} finally {
			start.countDown();
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private record FinancialState(long sourceBalance, long destinationBalance, long transactionCount, long entryCount,
								  long idempotencyCount, String transactionRef,
								  BankTransaction.Status transactionStatus, List<Long> entryAmounts, String eventRef,
								  String eventPayload, OutboxEvent.Status eventStatus) {
	}
}