package com.wonday.wonbankapi.funding.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.funding.dto.SimulationFundingRequest;
import com.wonday.wonbankapi.funding.dto.SimulationFundingResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("모의 자금 공급 처리 서비스 단위 테스트")
class SimulationFundingProcessorTest {

	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";

	private static final Long ACCOUNT_ID = 101L;
	private static final Long OWNER_ID = 1L;
	private static final Long TRANSACTION_ID = 501L;

	private static final SimulationFundingRequest REQUEST = new SimulationFundingRequest(FUNDING_REF, 10_000L);

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankTransactionRepository transactions;

	@Mock
	private BankEntryRepository entries;

	private SimulationFundingProcessor processor;
	private BankCustomer owner;
	private BankAccount account;

	@BeforeEach
	void setUp() {
		processor = processorWithTarget(ACCOUNT_REF);

		owner = TestFixtures.customer(OWNER_ID, CustomerStatus.ACTIVE, CustomerType.CORPORATE);

		AccountNumberCrypto crypto = TestFixtures.crypto();
		String number = "1005123456789";

		account = BankAccount.openInsurerVerificationAccount(owner, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), "6789", TestFixtures.nowUtc());

		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);
		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);
	}

	@Test
	@DisplayName("공급 금액만큼 잔액을 늘리고 성공 거래와 입금 원장 한 건을 저장한다")
	void fundsAccountAndRecordsCreditEntry() {
		account.credit(100L);
		prepareNewFunding();

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);

			if (transaction.getId() == null) {
				// 최초 거래 저장은 잔액 증가 전에 실행되어야 한다.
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

		verify(transactions, times(2)).saveAndFlush(transactionCaptor.capture());

		BankTransaction saved = transactionCaptor.getValue();

		assertThat(saved.getTransactionType()).isEqualTo(TransactionType.MOCK_FUNDING);
		assertThat(saved.getClientService()).isEqualTo(ClientService.WONBANK);
		assertThat(saved.getSourceAccountId()).isNull();
		assertThat(saved.getDestinationAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(saved.getBusinessReference()).isEqualTo(FUNDING_REF);
		assertThat(saved.getAmount()).isEqualTo(10_000L);
		assertThat(saved.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(response.transactionRef()).isEqualTo(saved.getTransactionRef());

		ArgumentCaptor<BankEntry> entryCaptor = ArgumentCaptor.forClass(BankEntry.class);

		verify(entries).saveAndFlush(entryCaptor.capture());

		BankEntry entry = entryCaptor.getValue();

		assertThat(entry.getTransactionId()).isEqualTo(TRANSACTION_ID);
		assertThat(entry.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(entry.getEntryNo()).isEqualTo(2);
		assertThat(entry.getAmountSigned()).isEqualTo(10_000L);
		assertThat(entry.getCurrency()).isEqualTo("KRW");
		assertThat(entry.getRecordedAt()).isEqualTo(saved.getCompletedAt());
	}

	@Test
	@DisplayName("동일 공급 건이 이미 성공했으면 기존 결과만 반환한다")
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
		verifyNoInteractions(entries, customers);
	}

	@Test
	@DisplayName("같은 공급 참조값의 기존 금액이 다르면 409로 거절한다")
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
	@DisplayName("기존 공급 거래가 성공 상태가 아니면 재입금하지 않는다")
	void rejectsUnsuccessfulExistingFunding(Status status) {
		prepareTarget();

		BankTransaction existing = existingTransaction(ACCOUNT_ID, 10_000L);

		switch (status) {
			case REQUESTED -> {
				// 생성 직후 상태 유지.
			}
			case PROCESSING -> existing.markProcessing();
			case FAILED -> existing.fail("TEST_FAILURE", TestFixtures.nowUtc());
			default -> throw new IllegalArgumentException(status.name());
		}

		stubExisting(Optional.of(existing));

		assertRejectedWithoutWrites(409);
	}

	@Test
	@DisplayName("충전 계좌 설정이 없으면 저장소 호출 전에 503으로 거절한다")
	void rejectsMissingConfiguration() {
		SimulationFundingProcessor unconfigured = processorWithTarget("");

		assertHttpStatus(() -> unconfigured.process(REQUEST), 503);

		verifyNoInteractions(accounts, customers, transactions, entries);
	}

	@Test
	@DisplayName("설정된 충전 계좌를 찾지 못하면 503으로 거절한다")
	void rejectsMissingTargetAccount() {
		when(accounts.findTargetByAccountRef(ACCOUNT_REF)).thenReturn(Optional.empty());

		assertHttpStatus(() -> processor.process(REQUEST), 503);

		verifyNoInteractions(customers, transactions, entries);
	}

	@Test
	@DisplayName("계좌 잠금 조회에서 대상이 사라졌으면 503으로 거절한다")
	void rejectsMissingAccountDuringLock() {
		stubTargetProjection();

		when(accounts.findForBalanceChangeById(ACCOUNT_ID)).thenReturn(Optional.empty());

		assertHttpStatus(() -> processor.process(REQUEST), 503);

		verifyNoInteractions(customers, transactions, entries);
	}

	@ParameterizedTest
	@EnumSource(value = AccountType.class, names = {"INSURER_VERIFICATION"}, mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("인증 전용 계좌가 아니면 자금을 공급하지 않는다")
	void rejectsUnsupportedAccountType(AccountType type) {
		prepareTarget();
		stubExisting(Optional.empty());

		ReflectionTestUtils.setField(account, "accountType", type);

		assertRejectedWithoutWrites(503);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 해지된 계좌에는 자금을 공급하지 않는다")
	void rejectsInactiveAccount(AccountStatus status) {
		prepareTarget();
		stubExisting(Optional.empty());

		ReflectionTestUtils.setField(account, "status", status);

		assertRejectedWithoutWrites(503);
	}

	@Test
	@DisplayName("원화 계좌가 아니면 자금을 공급하지 않는다")
	void rejectsNonKrwAccount() {
		prepareTarget();
		stubExisting(Optional.empty());

		ReflectionTestUtils.setField(account, "currency", "USD");

		assertRejectedWithoutWrites(503);
	}

	@Test
	@DisplayName("계좌 소유자가 없으면 자금을 공급하지 않는다")
	void rejectsMissingOwner() {
		prepareTarget();
		stubExisting(Optional.empty());

		when(customers.findById(OWNER_ID)).thenReturn(Optional.empty());

		assertRejectedWithoutWrites(503);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"INDIVIDUAL", "SYSTEM"})
	@DisplayName("법인 고객 소유 계좌가 아니면 자금을 공급하지 않는다")
	void rejectsNonCorporateOwner(CustomerType type) {
		prepareNewFunding();

		ReflectionTestUtils.setField(owner, "customerType", type);

		assertRejectedWithoutWrites(503);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("계좌 소유자가 정지 또는 탈퇴 상태면 자금을 공급하지 않는다")
	void rejectsInactiveOwner(CustomerStatus status) {
		prepareNewFunding();

		ReflectionTestUtils.setField(owner, "status", status);

		assertRejectedWithoutWrites(503);
	}

	@Test
	@DisplayName("잔액 한도를 초과하면 잔액과 거래를 변경하지 않는다")
	void rejectsBalanceOverflow() {
		prepareNewFunding();

		account.credit(Long.MAX_VALUE - 9_999L);
		long previousBalance = account.getBalance();

		assertHttpStatus(() -> processor.process(REQUEST), 409);

		assertThat(account.getBalance()).isEqualTo(previousBalance);
		verify(transactions, never()).saveAndFlush(any(BankTransaction.class));
		verifyNoInteractions(entries);
	}

	@Test
	@DisplayName("거래 최초 저장 실패 시 잔액을 증가시키지 않는다")
	void transactionInsertFailureDoesNotCreditAccount() {
		prepareNewFunding();

		IllegalStateException failure = new IllegalStateException("테스트용 거래 저장 실패");

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(REQUEST)).isSameAs(failure);

		assertThat(account.getBalance()).isZero();
		verifyNoInteractions(entries);
	}

	@Test
	@DisplayName("입금 원장 저장 실패는 호출부로 전달한다")
	void propagatesEntrySaveFailure() {
		prepareNewFunding();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 원장 저장 실패");

		when(entries.saveAndFlush(any(BankEntry.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(REQUEST)).isSameAs(failure);

		verify(transactions, times(2)).saveAndFlush(any(BankTransaction.class));
	}

	private SimulationFundingProcessor processorWithTarget(String accountRef) {
		return new SimulationFundingProcessor(accounts, customers, transactions, entries, TestFixtures.CLOCK,
			accountRef);
	}

	private void stubTargetProjection() {
		TransferTarget target = mock(TransferTarget.class);

		when(target.getId()).thenReturn(ACCOUNT_ID);

		when(accounts.findTargetByAccountRef(ACCOUNT_REF)).thenReturn(Optional.of(target));
	}

	private void prepareTarget() {
		stubTargetProjection();

		when(accounts.findForBalanceChangeById(ACCOUNT_ID)).thenReturn(Optional.of(account));
	}

	private void stubExisting(Optional<BankTransaction> existing) {
		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.WONBANK,
			TransactionType.MOCK_FUNDING, FUNDING_REF)).thenReturn(existing);
	}

	private void prepareNewFunding() {
		prepareTarget();
		stubExisting(Optional.empty());

		when(customers.findById(OWNER_ID)).thenReturn(Optional.of(owner));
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

		verifyNoInteractions(entries);
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}