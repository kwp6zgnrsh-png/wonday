package com.wonday.wonbankapi.notification.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.notification.entity.BankNotification;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("내부 입출금 알림 생성 서비스 단위 테스트")
class BankNotificationCreationServiceTest {

	private static final Long EVENT_ID = 400L;
	private static final Long TRANSACTION_ID = 300L;
	private static final Long SOURCE_ID = 100L;
	private static final Long DESTINATION_ID = 200L;

	private static final String BUSINESS_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String EVENT_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	@Mock
	private OutboxEventRepository events;

	@Mock
	private BankTransactionRepository transactions;

	@Mock
	private BankEntryRepository entries;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private BankNotificationRepository notifications;

	@Captor
	private ArgumentCaptor<List<BankNotification>> notificationsCaptor;

	private BankNotificationCreationService service;

	private LocalDateTime now;
	private BankAccount source;
	private BankAccount destination;
	private BankTransaction transaction;
	private OutboxEvent event;
	private List<BankEntry> ledger;

	@BeforeEach
	void setUp() {
		service = new BankNotificationCreationService(events, transactions, entries, accounts, notifications,
			TestFixtures.CLOCK);

		now = TestFixtures.nowUtc();

		source = TestFixtures.account(10L);
		ReflectionTestUtils.setField(source, "id", SOURCE_ID);

		destination = TestFixtures.account(20L);
		ReflectionTestUtils.setField(destination, "id", DESTINATION_ID);

		prepareData(TransactionType.TRANSFER);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"TRANSFER", "PREMIUM", "CLAIM_PAYOUT", "SALARY",
		"ONE_WON_VERIFICATION", "MOCK_FUNDING"})
	@DisplayName("거래별 원장에 따라 이체는 두 건, 모의 충전은 한 건의 알림을 생성한다")
	void createsNotificationsForEachLedgerEntry(TransactionType type) {
		prepareData(type);
		stubLedger();
		stubAccounts();

		int created = service.createForEvent(EVENT_ID);

		int expectedCount = type == TransactionType.MOCK_FUNDING ? 1 : 2;

		assertThat(created).isEqualTo(expectedCount);

		InOrder order = inOrder(events, transactions, entries, notifications);

		order.verify(events).findForNotificationById(EVENT_ID);
		order.verify(transactions).findById(TRANSACTION_ID);
		order.verify(entries).findByTransactionIdOrderByEntryNoAsc(TRANSACTION_ID);
		order.verify(notifications).saveAllAndFlush(notificationsCaptor.capture());

		List<BankNotification> saved = notificationsCaptor.getValue();

		assertThat(saved).hasSize(expectedCount);

		for (int index = 0; index < ledger.size(); index++) {
			BankEntry entry = ledger.get(index);
			BankNotification notification = saved.get(index);

			Long expectedCustomerId = entry.getAccountId().equals(SOURCE_ID) ? 10L : 20L;

			assertThat(notification.getCustomerId()).isEqualTo(expectedCustomerId);
			assertThat(notification.getAccountId()).isEqualTo(entry.getAccountId());
			assertThat(notification.getTransactionId()).isEqualTo(TRANSACTION_ID);
			assertThat(notification.getEntryId()).isEqualTo(entry.getId());
			assertThat(notification.getOutboxEventId()).isEqualTo(EVENT_ID);
			assertThat(notification.getCreatedAt()).isEqualTo(now);
			assertThat(notification.getReadAt()).isNull();
		}

		assertThat(saved).extracting(BankNotification::getNotificationRef).doesNotHaveDuplicates();

		// 알림 생성만으로 이벤트를 발행 완료 상태로 변경하지 않는다.
		assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
		verify(events, never()).saveAndFlush(any(OutboxEvent.class));
	}

	@Test
	@DisplayName("기존 알림이 모두 있으면 계좌 조회와 추가 저장 없이 0을 반환한다")
	void skipsExistingNotifications() {
		stubLedger();

		BankNotification debitNotification = BankNotification.create(event, ledger.get(0), source, now);

		BankNotification creditNotification = BankNotification.create(event, ledger.get(1), destination, now);

		debitNotification.markRead(now.plusSeconds(1));

		when(notifications.findByOutboxEventIdAndEntryId(EVENT_ID, ledger.get(0).getId())).thenReturn(
			Optional.of(debitNotification));

		when(notifications.findByOutboxEventIdAndEntryId(EVENT_ID, ledger.get(1).getId())).thenReturn(
			Optional.of(creditNotification));

		int created = service.createForEvent(EVENT_ID);

		assertThat(created).isZero();
		assertThat(debitNotification.getReadAt()).isEqualTo(now.plusSeconds(1));

		verifyNoInteractions(accounts);
		verify(notifications, never()).saveAllAndFlush(anyList());
	}

	@Test
	@DisplayName("출금 알림이 이미 있으면 누락된 입금 알림만 생성한다")
	void createsOnlyMissingNotification() {
		stubLedger();

		BankNotification existing = BankNotification.create(event, ledger.get(0), source, now);

		when(notifications.findByOutboxEventIdAndEntryId(EVENT_ID, ledger.get(0).getId())).thenReturn(
			Optional.of(existing));

		when(accounts.findById(DESTINATION_ID)).thenReturn(Optional.of(destination));

		int created = service.createForEvent(EVENT_ID);

		assertThat(created).isEqualTo(1);

		verify(notifications).saveAllAndFlush(notificationsCaptor.capture());

		assertThat(notificationsCaptor.getValue()).singleElement().satisfies(notification -> {
			assertThat(notification.getCustomerId()).isEqualTo(20L);
			assertThat(notification.getAccountId()).isEqualTo(DESTINATION_ID);
			assertThat(notification.getEntryId()).isEqualTo(ledger.get(1).getId());
		});

		verify(accounts, never()).findById(SOURCE_ID);
	}

	@Test
	@DisplayName("현재 시각보다 원장 기록이 늦으면 그 시각 이후로 알림을 생성한다")
	void doesNotCreateBeforeEventOrLedgerTime() {
		ReflectionTestUtils.setField(event, "occurredAt", now.plusSeconds(1));

		for (BankEntry entry : ledger) {
			ReflectionTestUtils.setField(entry, "recordedAt", now.plusSeconds(2));
		}

		stubLedger();
		stubAccounts();

		service.createForEvent(EVENT_ID);

		verify(notifications).saveAllAndFlush(notificationsCaptor.capture());

		assertThat(notificationsCaptor.getValue()).extracting(BankNotification::getCreatedAt)
			.containsOnly(now.plusSeconds(2));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("이벤트 ID가 없거나 0 이하이면 DB 조회 전에 거절한다")
	void rejectsInvalidEventId(Long eventId) {
		assertThatThrownBy(() -> service.createForEvent(eventId)).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(events, transactions, entries, accounts, notifications);
	}

	@Test
	@DisplayName("이벤트가 없으면 거래 조회와 알림 저장을 시작하지 않는다")
	void rejectsMissingEvent() {
		when(events.findForNotificationById(EVENT_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(transactions, entries, accounts, notifications);
	}

	@Test
	@DisplayName("거래 완료 유형이 아닌 이벤트는 처리하지 않는다")
	void rejectsUnsupportedEventType() {
		ReflectionTestUtils.setField(event, "eventType", "UNSUPPORTED_EVENT");

		stubEvent();

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(transactions, entries, accounts, notifications);
	}

	@Test
	@DisplayName("이벤트에 연결된 거래가 없으면 알림을 생성하지 않는다")
	void rejectsMissingTransaction() {
		stubEvent();

		when(transactions.findById(TRANSACTION_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(entries, accounts, notifications);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"REQUESTED", "PROCESSING", "FAILED"})
	@DisplayName("거래가 성공 상태가 아니면 원장 조회와 알림 생성을 하지 않는다")
	void rejectsUnsuccessfulTransaction(Status status) {
		ReflectionTestUtils.setField(transaction, "status", status);

		stubTransaction();

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(entries, accounts, notifications);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1, 3})
	@DisplayName("이체 원장이 두 건이 아니면 알림을 생성하지 않는다")
	void rejectsIncompleteOrExcessTransferLedger(int count) {
		List<BankEntry> invalidLedger = switch (count) {
			case 0 -> List.of();
			case 1 -> List.of(ledger.get(0));
			case 3 -> List.of(ledger.get(0), ledger.get(1), ledger.get(1));
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		};

		stubTransaction();

		when(entries.findByTransactionIdOrderByEntryNoAsc(TRANSACTION_ID)).thenReturn(invalidLedger);

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(accounts, notifications);
	}

	@Test
	@DisplayName("모의 충전의 입금 원장이 없으면 알림을 생성하지 않는다")
	void rejectsMissingFundingLedger() {
		prepareData(TransactionType.MOCK_FUNDING);
		stubTransaction();

		when(entries.findByTransactionIdOrderByEntryNoAsc(TRANSACTION_ID)).thenReturn(List.of());

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(accounts, notifications);
	}

	@ParameterizedTest
	@ValueSource(strings = {"id", "transaction", "sequence", "account", "amount", "currency"})
	@DisplayName("원장의 ID·거래·순번·계좌·금액·통화가 잘못되면 저장 전에 거절한다")
	void rejectsInvalidLedgerEntry(String invalidCase) {
		BankEntry credit = ledger.get(1);

		switch (invalidCase) {
			case "id" -> ReflectionTestUtils.setField(credit, "id", null);
			case "transaction" -> ReflectionTestUtils.setField(credit, "transactionId", 999L);
			case "sequence" -> ReflectionTestUtils.setField(credit, "entryNo", 1);
			case "account" -> ReflectionTestUtils.setField(credit, "accountId", 999L);
			case "amount" -> ReflectionTestUtils.setField(credit, "amountSigned", transaction.getAmount() + 1L);
			case "currency" -> ReflectionTestUtils.setField(credit, "currency", "USD");
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		stubLedger();

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(accounts, notifications);
	}

	@Test
	@DisplayName("입금 계좌가 없으면 앞서 준비한 출금 알림도 저장하지 않는다")
	void missingAccountPreventsSavingPreparedNotifications() {
		stubLedger();

		when(accounts.findById(SOURCE_ID)).thenReturn(Optional.of(source));
		when(accounts.findById(DESTINATION_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isInstanceOf(IllegalStateException.class);

		verify(notifications, never()).saveAllAndFlush(anyList());
	}

	@Test
	@DisplayName("알림 저장 실패를 숨기지 않고 호출부로 전달한다")
	void propagatesNotificationSaveFailure() {
		stubLedger();
		stubAccounts();

		IllegalStateException failure = new IllegalStateException("테스트 알림 저장 실패");

		doThrow(failure).when(notifications).saveAllAndFlush(anyList());

		assertThatThrownBy(() -> service.createForEvent(EVENT_ID)).isSameAs(failure);

		assertThat(event.getStatus()).isEqualTo(OutboxEvent.Status.PENDING);
	}

	private void prepareData(TransactionType type) {
		transaction = switch (type) {
			case TRANSFER ->
				BankTransaction.requestTransfer(BUSINESS_REF, SOURCE_ID, DESTINATION_ID, 1_000L, "테스트 송금인", now);

			case PREMIUM ->
				BankTransaction.requestPremiumPayment(123L, 1L, SOURCE_ID, DESTINATION_ID, 11L, 1_000L, "테스트 납부자", now);

			case CLAIM_PAYOUT ->
				BankTransaction.requestClaimPayout(456L, SOURCE_ID, DESTINATION_ID, 12L, 1_000L, "테스트 보험사", now);

			case SALARY ->
				BankTransaction.requestSalaryPayment(789L, SOURCE_ID, DESTINATION_ID, 11L, 12L, 1_000L, "테스트 고용주", now);

			case ONE_WON_VERIFICATION ->
				BankTransaction.requestOneWonVerification(ClientService.FARM, BUSINESS_REF, SOURCE_ID, DESTINATION_ID,
					"원뱅킹000123", now);

			case MOCK_FUNDING -> BankTransaction.requestMockFunding(BUSINESS_REF, DESTINATION_ID, 1_000L, now);

			default -> throw new IllegalArgumentException(type.name());
		};

		ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
		transaction.succeed(now);

		event = OutboxEvent.pending(transaction, EVENT_REF, "{}");
		ReflectionTestUtils.setField(event, "id", EVENT_ID);

		BankEntry credit = BankEntry.credit(transaction, now);
		ReflectionTestUtils.setField(credit, "id", 502L);

		if (type == TransactionType.MOCK_FUNDING) {
			ledger = List.of(credit);
			return;
		}

		BankEntry debit = BankEntry.debit(transaction, now);
		ReflectionTestUtils.setField(debit, "id", 501L);

		ledger = List.of(debit, credit);
	}

	private void stubEvent() {
		when(events.findForNotificationById(EVENT_ID)).thenReturn(Optional.of(event));
	}

	private void stubTransaction() {
		stubEvent();

		when(transactions.findById(TRANSACTION_ID)).thenReturn(Optional.of(transaction));
	}

	private void stubLedger() {
		stubTransaction();

		when(entries.findByTransactionIdOrderByEntryNoAsc(TRANSACTION_ID)).thenReturn(ledger);
	}

	private void stubAccounts() {
		if (transaction.getSourceAccountId() != null) {
			when(accounts.findById(SOURCE_ID)).thenReturn(Optional.of(source));
		}

		when(accounts.findById(DESTINATION_ID)).thenReturn(Optional.of(destination));
	}
}