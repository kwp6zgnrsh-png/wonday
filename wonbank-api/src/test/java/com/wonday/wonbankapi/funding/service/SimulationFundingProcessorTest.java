package com.wonday.wonbankapi.funding.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.FundingTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.funding.dto.SimulationFundingRequest;
import com.wonday.wonbankapi.funding.dto.SimulationFundingResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

@ExtendWith(MockitoExtension.class)
@DisplayName("모의 자금 공급 처리 서비스 단위 테스트")
class SimulationFundingProcessorTest {

	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";

	private static final Long ACCOUNT_ID = 101L;
	private static final Long OWNER_ID = 1L;
	private static final Long TRANSACTION_ID = 501L;

	private static final SimulationFundingRequest REQUEST = new SimulationFundingRequest(FUNDING_REF, ACCOUNT_REF,
		10_000L);

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankTransactionRepository transactions;

	@Mock
	private BankEntryRepository entries;

	@Mock
	private EntityManager entityManager;

	@Mock
	private TransactionOutboxService outboxService;

	private SimulationFundingProcessor processor;
	private BankCustomer owner;
	private BankAccount account;

	@BeforeEach
	void setUp() {
		processor = new SimulationFundingProcessor(accounts, customers, transactions, entries, outboxService,
			TestFixtures.CLOCK, entityManager, "020");

		owner = TestFixtures.customer(OWNER_ID, CustomerStatus.ACTIVE, CustomerType.CORPORATE);

		AccountNumberCrypto crypto = TestFixtures.crypto();
		String number = "1005123456789";

		account = BankAccount.openInsurerVerificationAccount(owner, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), "6789", TestFixtures.nowUtc());

		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);
		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);
	}

	@Test
	@DisplayName("잔액을 늘리고 성공 거래·입금 원장·outbox 순서로 저장한다")
	void fundsAccountAndRecordsCreditEntry() {
		account.credit(100L);
		prepareNewFunding();

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);

			if (transaction.getId() == null) {
				assertThat(account.getBalance()).isEqualTo(100L);
				assertThat(transaction.getStatus()).isEqualTo(Status.REQUESTED);

				ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
			} else {
				assertThat(account.getBalance()).isEqualTo(10_100L);
				assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
			}

			return transaction;
		});

		SimulationFundingResponse response = processor.process(REQUEST);

		assertThat(account.getBalance()).isEqualTo(10_100L);
		assertThat(response.fundingRef()).isEqualTo(FUNDING_REF);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.amount()).isEqualTo(10_000L);
		assertThat(response.currency()).isEqualTo("KRW");
		assertThat(response.completedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.completedAt().toInstant()).isEqualTo(TestFixtures.nowUtc().toInstant(ZoneOffset.UTC));

		ArgumentCaptor<BankTransaction> transactionCaptor = ArgumentCaptor.forClass(BankTransaction.class);

		ArgumentCaptor<BankEntry> entryCaptor = ArgumentCaptor.forClass(BankEntry.class);

		InOrder writeOrder = inOrder(transactions, entries, outboxService);

		writeOrder.verify(transactions, times(2)).saveAndFlush(transactionCaptor.capture());

		BankTransaction saved = transactionCaptor.getValue();

		writeOrder.verify(entries).saveAndFlush(entryCaptor.capture());
		writeOrder.verify(outboxService).recordSucceeded(same(saved));
		writeOrder.verifyNoMoreInteractions();

		assertThat(saved.getId()).isEqualTo(TRANSACTION_ID);
		assertThat(saved.getTransactionType()).isEqualTo(TransactionType.MOCK_FUNDING);
		assertThat(saved.getClientService()).isEqualTo(ClientService.WONBANK);
		assertThat(saved.getSourceAccountId()).isNull();
		assertThat(saved.getDestinationAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(saved.getBusinessReference()).isEqualTo(FUNDING_REF);
		assertThat(saved.getAmount()).isEqualTo(10_000L);
		assertThat(saved.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(saved.getCompletedAt()).isEqualTo(TestFixtures.nowUtc());
		assertThat(response.transactionRef()).isEqualTo(saved.getTransactionRef());

		BankEntry entry = entryCaptor.getValue();

		assertThat(entry.getTransactionId()).isEqualTo(TRANSACTION_ID);
		assertThat(entry.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(entry.getEntryNo()).isEqualTo(2);
		assertThat(entry.getAmountSigned()).isEqualTo(10_000L);
		assertThat(entry.getCurrency()).isEqualTo("KRW");
		assertThat(entry.getRecordedAt()).isEqualTo(saved.getCompletedAt());
	}

	@Test
	@DisplayName("고객을 잠그고 상태를 새로 읽은 뒤 계좌를 잠근다")
	void refreshesLockedCustomerBeforeAccountLock() {
		prepareNewFunding();
		assignTransactionIdOnSave();

		processor.process(REQUEST);

		InOrder order = inOrder(accounts, customers, entityManager, transactions);

		order.verify(accounts).findFundingTargetByAccountRef(ACCOUNT_REF);
		order.verify(customers).findForAccountGrantById(OWNER_ID);
		order.verify(entityManager).refresh(owner, LockModeType.PESSIMISTIC_WRITE);
		order.verify(accounts).findForBalanceChangeById(ACCOUNT_ID);
		order.verify(transactions)
			.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.WONBANK,
				TransactionType.MOCK_FUNDING, FUNDING_REF);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("새로 읽은 본인 고객 상태가 정지·탈퇴이면 충전과 이벤트 생성을 거절한다")
	void rejectsInactiveStatusLoadedByRefresh(CustomerStatus status) {
		ReflectionTestUtils.setField(owner, "customerType", CustomerType.INDIVIDUAL);
		ReflectionTestUtils.setField(owner, "customerRole", CustomerRole.ADMIN);
		ReflectionTestUtils.setField(account, "accountType", AccountType.CUSTOMER);

		prepareNewFunding();

		assertThat(owner.getStatus()).isEqualTo(CustomerStatus.ACTIVE);

		// DB에서 새 상태를 읽어 엔티티에 반영하는 상황을 재현한다.
		doAnswer(invocation -> {
			ReflectionTestUtils.setField(owner, "status", status);
			return null;
		}).when(entityManager).refresh(owner, LockModeType.PESSIMISTIC_WRITE);

		assertRejectedWithoutWrites(503);

		assertThat(owner.getStatus()).isEqualTo(status);
		verify(entityManager).refresh(owner, LockModeType.PESSIMISTIC_WRITE);
	}

	@ParameterizedTest
	@EnumSource(value = AccountType.class, names = {"CUSTOMER", "INSURER_VERIFICATION", "INSURER_OPERATING", "REWARD_POOL"})
	@DisplayName("개인 계좌와 보험사 인증·공용 계좌에 자금을 공급하고 이벤트를 기록한다")
	void fundsSupportedAccountTypes(AccountType type) {
		ReflectionTestUtils.setField(account, "accountType", type);

		CustomerType ownerType = type == AccountType.CUSTOMER ? CustomerType.INDIVIDUAL : CustomerType.CORPORATE;

		ReflectionTestUtils.setField(owner, "customerType", ownerType);

		prepareNewFunding();
		assignTransactionIdOnSave();

		SimulationFundingResponse response = processor.process(REQUEST);

		assertThat(account.getBalance()).isEqualTo(10_000L);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.amount()).isEqualTo(10_000L);

		verify(entries).saveAndFlush(any(BankEntry.class));
		verify(outboxService).recordSucceeded(any(BankTransaction.class));
	}

	@ParameterizedTest
	@EnumSource(value = AccountType.class, names = {"CUSTOMER", "INSURER_VERIFICATION",
		"INSURER_OPERATING", "REWARD_POOL"}, mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("허용하지 않은 유형의 계좌에는 자금을 공급하지 않는다")
	void rejectsUnsupportedAccountType(AccountType type) {
		ReflectionTestUtils.setField(account, "accountType", type);

		prepareNewFunding();

		assertRejectedWithoutWrites(503);
	}

	@ParameterizedTest
	@MethodSource("invalidOwnerTypes")
	@DisplayName("계좌 유형에 맞지 않는 소유자 유형은 거절한다")
	void rejectsMismatchedOwnerType(AccountType accountType, CustomerType customerType) {
		ReflectionTestUtils.setField(account, "accountType", accountType);
		ReflectionTestUtils.setField(owner, "customerType", customerType);

		prepareNewFunding();

		assertRejectedWithoutWrites(503);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 해지된 계좌에는 자금을 공급하지 않는다")
	void rejectsInactiveAccount(AccountStatus status) {
		ReflectionTestUtils.setField(account, "status", status);

		prepareNewFunding();

		assertRejectedWithoutWrites(503);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴한 고객의 계좌에는 자금을 공급하지 않는다")
	void rejectsInactiveOwner(CustomerStatus status) {
		ReflectionTestUtils.setField(owner, "status", status);

		prepareNewFunding();

		assertRejectedWithoutWrites(503);
	}

	@Test
	@DisplayName("다른 은행 코드의 계좌에는 자금을 공급하지 않는다")
	void rejectsDifferentBankCode() {
		ReflectionTestUtils.setField(account, "bankCode", "004");

		prepareNewFunding();

		assertRejectedWithoutWrites(503);
	}

	@Test
	@DisplayName("원화 계좌가 아니면 자금을 공급하지 않는다")
	void rejectsNonKrwAccount() {
		ReflectionTestUtils.setField(account, "currency", "USD");

		prepareNewFunding();

		assertRejectedWithoutWrites(503);
	}

	@Test
	@DisplayName("요청한 계좌를 찾지 못하면 고객 조회 전에 거절한다")
	void rejectsMissingTargetAccount() {
		when(accounts.findFundingTargetByAccountRef(ACCOUNT_REF)).thenReturn(Optional.empty());

		assertHttpStatus(() -> processor.process(REQUEST), 503);

		verifyNoInteractions(customers, entityManager, transactions, entries, outboxService);
	}

	@Test
	@DisplayName("잠금 조회에서 고객이 사라졌으면 계좌를 잠그지 않는다")
	void rejectsMissingOwner() {
		FundingTarget target = mock(FundingTarget.class);

		when(target.getCustomerId()).thenReturn(OWNER_ID);
		when(accounts.findFundingTargetByAccountRef(ACCOUNT_REF)).thenReturn(Optional.of(target));
		when(customers.findForAccountGrantById(OWNER_ID)).thenReturn(Optional.empty());

		assertHttpStatus(() -> processor.process(REQUEST), 503);

		verify(accounts, never()).findForBalanceChangeById(anyLong());
		verifyNoInteractions(entityManager, transactions, entries, outboxService);
	}

	@Test
	@DisplayName("잠금 조회에서 계좌가 사라졌으면 거래와 이벤트를 생성하지 않는다")
	void rejectsMissingAccountDuringLock() {
		stubTargetProjection();

		when(customers.findForAccountGrantById(OWNER_ID)).thenReturn(Optional.of(owner));
		when(accounts.findForBalanceChangeById(ACCOUNT_ID)).thenReturn(Optional.empty());

		assertHttpStatus(() -> processor.process(REQUEST), 503);

		verify(entityManager).refresh(owner, LockModeType.PESSIMISTIC_WRITE);
		verifyNoInteractions(transactions, entries, outboxService);
	}

	@Test
	@DisplayName("잠근 계좌의 소유자가 조회한 고객과 다르면 거절한다")
	void rejectsChangedAccountOwner() {
		prepareTarget();

		ReflectionTestUtils.setField(account, "customerId", 2L);

		assertRejectedWithoutWrites(503);

		verifyNoInteractions(transactions);
	}

	@Test
	@DisplayName("잠근 계좌의 참조값이 요청과 다르면 거절한다")
	void rejectsDifferentAccountReference() {
		prepareTarget();

		ReflectionTestUtils.setField(account, "accountRef", "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff");

		assertRejectedWithoutWrites(503);

		verifyNoInteractions(transactions);
	}

	@Test
	@DisplayName("이미 성공한 공급 건은 잔액 변경과 이벤트 생성 없이 기존 결과를 반환한다")
	void replaysSucceededFundingWithoutChangingBalance() {
		prepareTarget();
		account.credit(300L);

		BankTransaction existing = existingTransaction(ACCOUNT_ID, 10_000L);
		existing.succeed(TestFixtures.nowUtc());

		stubExisting(Optional.of(existing));

		SimulationFundingResponse response = processor.process(REQUEST);

		assertThat(response.transactionRef()).isEqualTo(existing.getTransactionRef());
		assertThat(response.amount()).isEqualTo(10_000L);
		assertThat(account.getBalance()).isEqualTo(300L);

		verify(transactions, never()).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("같은 공급 참조값의 기존 금액이 다르면 이벤트 생성 없이 409로 거절한다")
	void rejectsDifferentAmountForExistingFunding() {
		prepareTarget();

		BankTransaction existing = existingTransaction(ACCOUNT_ID, 20_000L);
		existing.succeed(TestFixtures.nowUtc());

		stubExisting(Optional.of(existing));

		assertRejectedWithoutWrites(409);
	}

	@Test
	@DisplayName("같은 공급 참조값의 기존 입금 계좌가 다르면 409로 거절한다")
	void rejectsDifferentAccountForExistingFunding() {
		prepareTarget();

		BankTransaction existing = existingTransaction(102L, 10_000L);
		existing.succeed(TestFixtures.nowUtc());

		stubExisting(Optional.of(existing));

		assertRejectedWithoutWrites(409);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"REQUESTED", "PROCESSING", "FAILED"})
	@DisplayName("기존 공급 거래가 성공 상태가 아니면 재입금과 이벤트 생성을 하지 않는다")
	void rejectsUnsuccessfulExistingFunding(Status status) {
		prepareTarget();

		BankTransaction existing = existingTransaction(ACCOUNT_ID, 10_000L);

		switch (status) {
			case REQUESTED -> {
				// 생성 직후 상태를 유지한다.
			}
			case PROCESSING -> existing.markProcessing();
			case FAILED -> existing.fail("TEST_FAILURE", TestFixtures.nowUtc());
			default -> throw new IllegalArgumentException(status.name());
		}

		stubExisting(Optional.of(existing));

		assertRejectedWithoutWrites(409);
	}

	@Test
	@DisplayName("잔액 한도를 초과하면 잔액·거래·원장·이벤트를 변경하지 않는다")
	void rejectsBalanceOverflow() {
		prepareNewFunding();

		account.credit(Long.MAX_VALUE - 9_999L);
		long previousBalance = account.getBalance();

		assertHttpStatus(() -> processor.process(REQUEST), 409);

		assertThat(account.getBalance()).isEqualTo(previousBalance);

		verify(transactions, never()).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("거래 최초 저장 실패 시 잔액을 증가시키지 않고 이벤트도 생성하지 않는다")
	void transactionInsertFailureDoesNotCreditAccount() {
		prepareNewFunding();

		IllegalStateException failure = new IllegalStateException("테스트용 거래 저장 실패");

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(REQUEST)).isSameAs(failure);

		assertThat(account.getBalance()).isZero();
		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("성공 상태 저장 실패를 전파하고 원장과 이벤트를 생성하지 않는다")
	void propagatesCompletedTransactionSaveFailure() {
		prepareNewFunding();

		IllegalStateException failure = new IllegalStateException("테스트용 성공 상태 저장 실패");

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);
			ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
			return transaction;
		}).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(REQUEST)).isSameAs(failure);

		verify(transactions, times(2)).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("입금 원장 저장 실패를 전파하고 outbox를 호출하지 않는다")
	void propagatesEntrySaveFailure() {
		prepareNewFunding();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 원장 저장 실패");

		when(entries.saveAndFlush(any(BankEntry.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(REQUEST)).isSameAs(failure);

		verify(transactions, times(2)).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(outboxService);
	}

	@Test
	@DisplayName("완료된 충전 거래를 outbox에 전달하고 저장 실패를 그대로 전파한다")
	void propagatesOutboxSaveFailure() {
		prepareNewFunding();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 outbox 저장 실패");

		doAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);

			assertThat(transaction.getId()).isEqualTo(TRANSACTION_ID);
			assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
			assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.MOCK_FUNDING);
			assertThat(transaction.getSourceAccountId()).isNull();
			assertThat(transaction.getDestinationAccountId()).isEqualTo(ACCOUNT_ID);
			assertThat(transaction.getAmount()).isEqualTo(10_000L);
			assertThat(transaction.getCompletedAt()).isEqualTo(TestFixtures.nowUtc());

			throw failure;
		}).when(outboxService).recordSucceeded(any(BankTransaction.class));

		assertThatThrownBy(() -> processor.process(REQUEST)).isSameAs(failure);

		InOrder writeOrder = inOrder(transactions, entries, outboxService);

		writeOrder.verify(transactions, times(2)).saveAndFlush(any(BankTransaction.class));

		writeOrder.verify(entries).saveAndFlush(any(BankEntry.class));
		writeOrder.verify(outboxService).recordSucceeded(any(BankTransaction.class));

		writeOrder.verifyNoMoreInteractions();
	}

	private void stubTargetProjection() {
		FundingTarget target = mock(FundingTarget.class);

		when(target.getId()).thenReturn(ACCOUNT_ID);
		when(target.getCustomerId()).thenReturn(OWNER_ID);

		when(accounts.findFundingTargetByAccountRef(ACCOUNT_REF)).thenReturn(Optional.of(target));
	}

	private void prepareTarget() {
		stubTargetProjection();

		when(customers.findForAccountGrantById(OWNER_ID)).thenReturn(Optional.of(owner));
		when(accounts.findForBalanceChangeById(ACCOUNT_ID)).thenReturn(Optional.of(account));
	}

	private void prepareNewFunding() {
		prepareTarget();
		stubExisting(Optional.empty());
	}

	private void stubExisting(Optional<BankTransaction> existing) {
		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.WONBANK,
			TransactionType.MOCK_FUNDING, FUNDING_REF)).thenReturn(existing);
	}

	private BankTransaction existingTransaction(Long destinationAccountId, long amount) {
		BankTransaction transaction = BankTransaction.requestMockFunding(FUNDING_REF, destinationAccountId, amount,
			TestFixtures.nowUtc());

		ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);

		return transaction;
	}

	private void assignTransactionIdOnSave() {
		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);

			if (transaction.getId() == null) {
				ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
			}

			return transaction;
		});
	}

	private void assertRejectedWithoutWrites(int expectedStatus) {
		assertHttpStatus(() -> processor.process(REQUEST), expectedStatus);

		assertThat(account.getBalance()).isZero();

		verify(transactions, never()).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}

	private static Stream<Arguments> invalidOwnerTypes() {
		return Stream.of(Arguments.of(AccountType.CUSTOMER, CustomerType.CORPORATE),
			Arguments.of(AccountType.CUSTOMER, CustomerType.SYSTEM),
			Arguments.of(AccountType.INSURER_VERIFICATION, CustomerType.INDIVIDUAL),
			Arguments.of(AccountType.INSURER_VERIFICATION, CustomerType.SYSTEM),
			Arguments.of(AccountType.INSURER_OPERATING, CustomerType.INDIVIDUAL),
			Arguments.of(AccountType.INSURER_OPERATING, CustomerType.SYSTEM),
			Arguments.of(AccountType.REWARD_POOL, CustomerType.INDIVIDUAL),
			Arguments.of(AccountType.REWARD_POOL, CustomerType.SYSTEM));
	}
}