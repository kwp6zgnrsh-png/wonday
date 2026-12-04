package com.wonday.wonbankapi.transfer.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.TransferTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;
import com.wonday.wonbankapi.transfer.dto.TransferRequest;
import com.wonday.wonbankapi.transfer.dto.TransferResponse;

@ExtendWith(MockitoExtension.class)
@DisplayName("일반 이체 처리 서비스 단위 테스트")
class TransferProcessorTest {

	private static final String TRANSFER_REF = "33333333-4444-4555-8666-777777777777";

	private static final String SOURCE_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String DESTINATION_NUMBER = "1002123456789";

	private static final Long SENDER_ID = 1L;
	private static final Long RECIPIENT_ID = 2L;

	private static final TransferRequest REQUEST = new TransferRequest(TRANSFER_REF, SOURCE_REF, "020",
		DESTINATION_NUMBER, 1_000L);

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankTransactionRepository transactions;

	@Mock
	private BankEntryRepository entries;

	@Mock
	private TransactionOutboxService outboxService;

	@Captor
	private ArgumentCaptor<Iterable<BankEntry>> entryCaptor;

	private final AccountNumberCrypto crypto = TestFixtures.crypto();

	private TransferProcessor processor;
	private BankCustomer sender;
	private BankCustomer recipient;
	private BankAccount source;
	private BankAccount destination;

	@BeforeEach
	void setUp() {
		processor = new TransferProcessor(accounts, customers, transactions, entries, crypto, outboxService,
			TestFixtures.CLOCK, "020");

		sender = TestFixtures.customer(SENDER_ID);
		recipient = TestFixtures.customer(RECIPIENT_ID);

		source = TestFixtures.account(SENDER_ID);
		destination = TestFixtures.account(RECIPIENT_ID);

		ReflectionTestUtils.setField(source, "id", 101L);
		ReflectionTestUtils.setField(source, "accountRef", SOURCE_REF);
		ReflectionTestUtils.setField(destination, "id", 102L);

		source.credit(5_000L);
		destination.credit(200L);
	}

	@ParameterizedTest
	@ValueSource(longs = {101L, 103L})
	@DisplayName("작은 계좌 ID부터 잠그고 성공 거래·원장·outbox 순서로 저장한다")
	void transfersWithConsistentLockOrder(long sourceId) {
		ReflectionTestUtils.setField(source, "id", sourceId);

		prepareLockedAccounts();
		allowRecipient();
		assignTransactionIdOnSave();

		TransferResponse response = processor.process(SENDER_ID, REQUEST);

		assertThat(source.getBalance()).isEqualTo(4_000L);
		assertThat(destination.getBalance()).isEqualTo(1_200L);
		assertThat(source.getBalance() + destination.getBalance()).isEqualTo(5_200L);

		InOrder lockOrder = inOrder(accounts);

		lockOrder.verify(accounts).findForBalanceChangeById(Math.min(sourceId, destination.getId()));
		lockOrder.verify(accounts).findForBalanceChangeById(Math.max(sourceId, destination.getId()));

		ArgumentCaptor<BankTransaction> transactionCaptor = ArgumentCaptor.forClass(BankTransaction.class);

		verify(transactions, times(2)).saveAndFlush(transactionCaptor.capture());

		BankTransaction transaction = transactionCaptor.getValue();

		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.TRANSFER);
		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.getBusinessReference()).isEqualTo(TRANSFER_REF);
		assertThat(transaction.getSourceAccountId()).isEqualTo(sourceId);
		assertThat(transaction.getDestinationAccountId()).isEqualTo(destination.getId());
		assertThat(transaction.getAmount()).isEqualTo(1_000L);
		assertThat(transaction.getDepositorName()).isEqualTo(sender.getName());

		verify(entries).saveAllAndFlush(entryCaptor.capture());

		List<BankEntry> ledger = StreamSupport.stream(entryCaptor.getValue().spliterator(), false).toList();

		assertThat(ledger).hasSize(2);

		BankEntry debit = ledger.get(0);
		BankEntry credit = ledger.get(1);

		assertThat(debit.getEntryNo()).isEqualTo(1);
		assertThat(debit.getAccountId()).isEqualTo(sourceId);
		assertThat(debit.getAmountSigned()).isEqualTo(-1_000L);

		assertThat(credit.getEntryNo()).isEqualTo(2);
		assertThat(credit.getAccountId()).isEqualTo(destination.getId());
		assertThat(credit.getAmountSigned()).isEqualTo(1_000L);

		assertThat(debit.getAmountSigned() + credit.getAmountSigned()).isZero();

		InOrder writeOrder = inOrder(transactions, entries, outboxService);

		writeOrder.verify(transactions, times(2)).saveAndFlush(same(transaction));
		writeOrder.verify(entries).saveAllAndFlush(any());
		writeOrder.verify(outboxService).recordSucceeded(same(transaction));

		assertThat(response.transferRef()).isEqualTo(TRANSFER_REF);
		assertThat(response.transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(response.sourceAccountRef()).isEqualTo(SOURCE_REF);
		assertThat(response.destinationBankCode()).isEqualTo("020");
		assertThat(response.destinationLastFour()).isEqualTo(destination.getLastFour());
		assertThat(response.amount()).isEqualTo(1_000L);
		assertThat(response.currency()).isEqualTo("KRW");

		assertThat(response.completedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.completedAt().toInstant()).isEqualTo(TestFixtures.nowUtc().toInstant(ZoneOffset.UTC));
	}

	@Test
	@DisplayName("본인 소유의 서로 다른 계좌 이체도 성공 이벤트를 저장한다")
	void transfersBetweenOwnAccounts() {
		ReflectionTestUtils.setField(destination, "customerId", SENDER_ID);

		prepareLockedAccounts();
		assignTransactionIdOnSave();

		processor.process(SENDER_ID, REQUEST);

		assertThat(source.getBalance()).isEqualTo(4_000L);
		assertThat(destination.getBalance()).isEqualTo(1_200L);

		verify(customers, never()).findById(RECIPIENT_ID);
		verify(outboxService).recordSucceeded(any(BankTransaction.class));
	}

	@Test
	@DisplayName("비로그인 요청은 저장소 호출 전에 401로 거절한다")
	void rejectsUnauthenticatedCustomer() {
		assertHttpStatus(() -> processor.process(null, REQUEST), 401);

		verifyNoInteractions(customers, accounts, transactions, entries, outboxService);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴한 송금인은 이체할 수 없다")
	void rejectsInactiveSender(CustomerStatus status) {
		ReflectionTestUtils.setField(sender, "status", status);
		allowSender();

		assertHttpStatus(() -> processor.process(SENDER_ID, REQUEST), 403);

		verifyNoInteractions(accounts, transactions, entries, outboxService);
	}

	@Test
	@DisplayName("다른 고객의 출금 계좌는 찾을 수 없는 계좌로 처리한다")
	void rejectsUnownedSourceAccount() {
		allowSender();

		when(accounts.findTargetByAccountRefAndCustomerId(SOURCE_REF, SENDER_ID)).thenReturn(Optional.empty());

		assertRejectedWithoutWrites(404);
	}

	@Test
	@DisplayName("같은 계좌로의 이체는 잠금을 획득하기 전에 거절한다")
	void rejectsSameAccount() {
		allowSender();
		stubTargets(source.getId(), source.getId());

		assertRejectedWithoutWrites(409);

		verify(accounts, never()).findForBalanceChangeById(anyLong());
	}

	@Test
	@DisplayName("잠금 후 출금 계좌의 소유자가 다르면 이체하지 않는다")
	void rechecksOwnershipAfterLock() {
		prepareLockedAccounts();

		ReflectionTestUtils.setField(source, "customerId", 999L);

		assertRejectedWithoutWrites(404);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("출금 또는 입금 계좌가 정지 상태면 이체하지 않는다")
	void rejectsInactiveAccount(boolean changeSource) {
		prepareLockedAccounts();

		BankAccount target = changeSource ? source : destination;

		ReflectionTestUtils.setField(target, "status", AccountStatus.SUSPENDED);

		assertRejectedWithoutWrites(409);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("출금 또는 입금 계좌가 개인용 계좌가 아니면 이체하지 않는다")
	void rejectsNonCustomerAccount(boolean changeSource) {
		prepareLockedAccounts();

		BankAccount target = changeSource ? source : destination;

		ReflectionTestUtils.setField(target, "accountType", AccountType.INSURER_VERIFICATION);

		assertRejectedWithoutWrites(409);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("수취인이 정지 또는 탈퇴 상태면 이체하지 않는다")
	void rejectsInactiveRecipient(CustomerStatus status) {
		prepareLockedAccounts();
		allowRecipient();

		ReflectionTestUtils.setField(recipient, "status", status);

		assertRejectedWithoutWrites(409);
	}

	@Test
	@DisplayName("잔액이 부족하면 거래·원장·outbox를 저장하지 않는다")
	void rejectsInsufficientBalance() {
		source.debit(4_500L);

		prepareLockedAccounts();
		allowRecipient();

		assertHttpStatus(() -> processor.process(SENDER_ID, REQUEST), 409);

		assertThat(source.getBalance()).isEqualTo(500L);
		assertThat(destination.getBalance()).isEqualTo(200L);

		assertNoWrites();
	}

	@Test
	@DisplayName("입금 계좌 잔액 한도를 초과하면 두 계좌를 변경하지 않는다")
	void rejectsDestinationBalanceOverflow() {
		destination.credit(Long.MAX_VALUE - 200L);

		prepareLockedAccounts();
		allowRecipient();

		assertHttpStatus(() -> processor.process(SENDER_ID, REQUEST), 409);

		assertThat(source.getBalance()).isEqualTo(5_000L);
		assertThat(destination.getBalance()).isEqualTo(Long.MAX_VALUE);

		assertNoWrites();
	}

	@Test
	@DisplayName("거래 최초 저장이 실패하면 잔액 변경과 후속 저장을 실행하지 않는다")
	void insertFailureDoesNotChangeBalances() {
		prepareLockedAccounts();
		allowRecipient();

		DataIntegrityViolationException failure = new DataIntegrityViolationException("테스트용 거래 저장 실패");

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(SENDER_ID, REQUEST)).isSameAs(failure);

		assertThat(source.getBalance()).isEqualTo(5_000L);
		assertThat(destination.getBalance()).isEqualTo(200L);

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("원장 저장 실패 시 outbox 저장을 실행하지 않는다")
	void propagatesEntrySaveFailure() {
		prepareLockedAccounts();
		allowRecipient();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 원장 저장 실패");

		when(entries.saveAllAndFlush(any())).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(SENDER_ID, REQUEST)).isSameAs(failure);

		verify(transactions, times(2)).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(outboxService);
	}

	@Test
	@DisplayName("outbox 저장 실패를 전달하여 전체 트랜잭션의 롤백을 유도한다")
	void propagatesOutboxSaveFailure() {
		prepareLockedAccounts();
		allowRecipient();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 outbox 저장 실패");

		when(outboxService.recordSucceeded(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(SENDER_ID, REQUEST)).isSameAs(failure);

		InOrder order = inOrder(entries, outboxService);

		order.verify(entries).saveAllAndFlush(any());
		order.verify(outboxService).recordSucceeded(any(BankTransaction.class));
	}

	private void allowSender() {
		when(customers.findById(SENDER_ID)).thenReturn(Optional.of(sender));
	}

	private void allowRecipient() {
		when(customers.findById(RECIPIENT_ID)).thenReturn(Optional.of(recipient));
	}

	private void stubTargets(Long sourceId, Long destinationId) {
		TransferTarget sourceTarget = mock(TransferTarget.class);
		TransferTarget destinationTarget = mock(TransferTarget.class);

		when(sourceTarget.getId()).thenReturn(sourceId);
		when(destinationTarget.getId()).thenReturn(destinationId);

		when(accounts.findTargetByAccountRefAndCustomerId(SOURCE_REF, SENDER_ID)).thenReturn(Optional.of(sourceTarget));

		when(accounts.findTargetByBankCodeAndAccountNumberHmac("020",
			crypto.fingerprint("020", DESTINATION_NUMBER))).thenReturn(Optional.of(destinationTarget));
	}

	private void prepareLockedAccounts() {
		allowSender();
		stubTargets(source.getId(), destination.getId());

		when(accounts.findForBalanceChangeById(source.getId())).thenReturn(Optional.of(source));

		when(accounts.findForBalanceChangeById(destination.getId())).thenReturn(Optional.of(destination));
	}

	private void assignTransactionIdOnSave() {
		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);

			if (transaction.getId() == null) {
				assertThat(source.getBalance()).isEqualTo(5_000L);
				assertThat(destination.getBalance()).isEqualTo(200L);

				ReflectionTestUtils.setField(transaction, "id", 501L);
			}

			return transaction;
		});
	}

	private void assertRejectedWithoutWrites(int expectedStatus) {
		assertHttpStatus(() -> processor.process(SENDER_ID, REQUEST), expectedStatus);

		assertThat(source.getBalance()).isEqualTo(5_000L);
		assertThat(destination.getBalance()).isEqualTo(200L);

		assertNoWrites();
	}

	private void assertNoWrites() {
		verify(transactions, never()).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}