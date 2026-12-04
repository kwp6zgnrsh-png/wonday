package com.wonday.wonbankapi.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.TransferTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("1원 인증 이체 서비스 단위 테스트")
class OneWonTransferServiceTest {

	private static final String SOURCE_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String VERIFICATION_REF = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	private static final String DEPOSITOR_NAME = "원뱅킹123456";

	private static final Long SOURCE_CUSTOMER_ID = 10L;
	private static final Long CUSTOMER_ID = 20L;
	private static final Long TRANSACTION_ID = 1000L;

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
	private ArgumentCaptor<List<BankEntry>> entriesCaptor;

	private OneWonTransferService service;

	private BankAccount source;
	private BankAccount destination;
	private BankCustomer sourceOwner;

	@BeforeEach
	void setUp() {
		service = newService(SOURCE_REF);

		source = TestFixtures.account(SOURCE_CUSTOMER_ID);
		ReflectionTestUtils.setField(source, "id", 100L);
		ReflectionTestUtils.setField(source, "accountRef", SOURCE_REF);
		ReflectionTestUtils.setField(source, "accountType", AccountType.INSURER_VERIFICATION);

		// 엔티티 단위 테스트에서만 사용하는 초기 재원이다.
		source.credit(100L);

		destination = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(destination, "id", 200L);

		sourceOwner = TestFixtures.customer(SOURCE_CUSTOMER_ID, CustomerStatus.ACTIVE, CustomerType.CORPORATE);
	}

	@ParameterizedTest(name = "{0}, 출금 ID {1}, 입금 ID {2}")
	@MethodSource("successfulCases")
	@DisplayName("계좌 ID 순서로 잠그고 거래·원장·outbox 순서로 저장한다")
	void transfersOneWon(ClientService clientService, Long sourceId, Long destinationId) {
		ReflectionTestUtils.setField(source, "id", sourceId);
		ReflectionTestUtils.setField(destination, "id", destinationId);

		stubAccounts();
		stubSourceOwner();
		stubTransactionSave();

		BankTransaction result = transfer(clientService);

		assertThat(source.getBalance()).isEqualTo(99L);
		assertThat(destination.getBalance()).isEqualTo(1L);

		assertThat(result.getId()).isEqualTo(TRANSACTION_ID);
		assertThat(result.getClientService()).isEqualTo(clientService);
		assertThat(result.getTransactionType()).isEqualTo(TransactionType.ONE_WON_VERIFICATION);
		assertThat(result.getBusinessReference()).isEqualTo(VERIFICATION_REF);
		assertThat(result.getSourceAccountId()).isEqualTo(sourceId);
		assertThat(result.getDestinationAccountId()).isEqualTo(destinationId);
		assertThat(result.getAmount()).isEqualTo(1L);
		assertThat(result.getDepositorName()).isEqualTo(DEPOSITOR_NAME);
		assertThat(result.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(result.getCompletedAt()).isEqualTo(TestFixtures.nowUtc());

		InOrder lockOrder = inOrder(accounts);

		lockOrder.verify(accounts).findForBalanceChangeById(Math.min(sourceId, destinationId));

		lockOrder.verify(accounts).findForBalanceChangeById(Math.max(sourceId, destinationId));

		InOrder writeOrder = inOrder(transactions, entries, outboxService);

		writeOrder.verify(transactions, times(2)).saveAndFlush(same(result));

		writeOrder.verify(entries).saveAllAndFlush(entriesCaptor.capture());

		writeOrder.verify(outboxService).recordSucceeded(same(result));

		writeOrder.verifyNoMoreInteractions();

		List<BankEntry> savedEntries = entriesCaptor.getValue();

		assertThat(savedEntries).hasSize(2);

		assertThat(savedEntries).extracting(BankEntry::getTransactionId)
			.containsExactly(TRANSACTION_ID, TRANSACTION_ID);

		assertThat(savedEntries).extracting(BankEntry::getAccountId).containsExactly(sourceId, destinationId);

		assertThat(savedEntries).extracting(BankEntry::getEntryNo).containsExactly(1, 2);

		assertThat(savedEntries).extracting(BankEntry::getAmountSigned).containsExactly(-1L, 1L);
	}

	static Stream<Arguments> successfulCases() {
		return Stream.of(Arguments.of(ClientService.FARM, 100L, 200L), Arguments.of(ClientService.FARM, 300L, 200L),
			Arguments.of(ClientService.INSURANCE, 100L, 200L), Arguments.of(ClientService.INSURANCE, 300L, 200L));
	}

	@Test
	@DisplayName("출금 잔액이 정확히 1원이면 전액 이체하고 이벤트를 기록한다")
	void transfersLastOneWon() {
		source.debit(99L);

		stubAccounts();
		stubSourceOwner();
		stubTransactionSave();

		BankTransaction result = transfer(ClientService.FARM);

		assertThat(source.getBalance()).isZero();
		assertThat(destination.getBalance()).isEqualTo(1L);

		verify(outboxService).recordSucceeded(same(result));
	}

	@Test
	@DisplayName("출금 계좌 미설정 시 503이며 DB 조회와 이벤트 생성을 시작하지 않는다")
	void rejectsMissingSourceConfiguration() {
		service = newService("");

		assertHttpStatus(HttpStatus.SERVICE_UNAVAILABLE);

		verifyNoInteractions(accounts, customers, transactions, entries, outboxService);
	}

	@Test
	@DisplayName("출금 계좌 설정이 UUID 형식이 아니면 구성을 거부한다")
	void rejectsMalformedSourceConfiguration() {
		assertThatThrownBy(() -> newService("invalid-reference")).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(outboxService);
	}

	@Test
	@DisplayName("설정한 출금 계좌가 없으면 503이며 이벤트를 생성하지 않는다")
	void rejectsMissingSourceAccount() {
		when(accounts.findTargetByAccountRef(SOURCE_REF)).thenReturn(Optional.empty());

		assertHttpStatus(HttpStatus.SERVICE_UNAVAILABLE);

		verifyNoInteractions(customers, transactions, entries, outboxService);
	}

	@Test
	@DisplayName("출금 계좌와 입금 계좌가 같으면 잠금과 이벤트 생성을 시작하지 않는다")
	void rejectsSameAccount() {
		when(accounts.findTargetByAccountRef(SOURCE_REF)).thenReturn(Optional.of(new Target(destination.getId())));

		assertHttpStatus(HttpStatus.CONFLICT);

		verify(accounts, never()).findForBalanceChangeById(any());
		verifyNoInteractions(customers, transactions, entries, outboxService);
	}

	@Test
	@DisplayName("입금 계좌가 없으면 404이며 거래와 이벤트를 생성하지 않는다")
	void rejectsMissingDestinationAccount() {
		when(accounts.findTargetByAccountRef(SOURCE_REF)).thenReturn(Optional.of(new Target(source.getId())));

		when(accounts.findForBalanceChangeById(source.getId())).thenReturn(Optional.of(source));

		when(accounts.findForBalanceChangeById(destination.getId())).thenReturn(Optional.empty());

		assertHttpStatus(HttpStatus.NOT_FOUND);

		assertUnchangedBalances();
		verifyNoInteractions(customers, transactions, entries, outboxService);
	}

	@ParameterizedTest
	@ValueSource(strings = {"type", "suspended", "closed", "currency"})
	@DisplayName("인증 전용·활성·원화 조건에 맞지 않는 출금 계좌는 거부한다")
	void rejectsUnavailableSource(String invalidCase) {
		switch (invalidCase) {
			case "type" -> ReflectionTestUtils.setField(source, "accountType", AccountType.CUSTOMER);
			case "suspended" -> ReflectionTestUtils.setField(source, "status", AccountStatus.SUSPENDED);
			case "closed" -> ReflectionTestUtils.setField(source, "status", AccountStatus.CLOSED);
			case "currency" -> ReflectionTestUtils.setField(source, "currency", "USD");
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		stubAccounts();

		assertHttpStatus(HttpStatus.SERVICE_UNAVAILABLE);
		assertUnchangedBalances();

		verifyNoInteractions(customers, transactions, entries, outboxService);
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing", "individual", "suspended", "closed"})
	@DisplayName("출금 계좌 소유자가 활성 법인 고객이 아니면 거부한다")
	void rejectsUnavailableSourceOwner(String invalidCase) {
		switch (invalidCase) {
			case "individual" -> ReflectionTestUtils.setField(sourceOwner, "customerType", CustomerType.INDIVIDUAL);
			case "suspended" -> ReflectionTestUtils.setField(sourceOwner, "status", CustomerStatus.SUSPENDED);
			case "closed" -> ReflectionTestUtils.setField(sourceOwner, "status", CustomerStatus.CLOSED);
			case "missing" -> {
			}
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		stubAccounts();

		when(customers.findById(SOURCE_CUSTOMER_ID)).thenReturn(
			invalidCase.equals("missing") ? Optional.empty() : Optional.of(sourceOwner));

		assertHttpStatus(HttpStatus.SERVICE_UNAVAILABLE);
		assertUnchangedBalances();

		verifyNoInteractions(transactions, entries, outboxService);
	}

	@Test
	@DisplayName("입금 계좌 소유자가 요청 고객과 다르면 403이며 이벤트를 생성하지 않는다")
	void rejectsDestinationOwnerMismatch() {
		ReflectionTestUtils.setField(destination, "customerId", 999L);

		stubAccounts();
		stubSourceOwner();

		assertHttpStatus(HttpStatus.FORBIDDEN);
		assertUnchangedBalances();

		verifyNoInteractions(transactions, entries, outboxService);
	}

	@ParameterizedTest
	@ValueSource(strings = {"type", "suspended", "closed", "currency"})
	@DisplayName("개인용·활성·원화 조건에 맞지 않는 입금 계좌는 거부한다")
	void rejectsUnavailableDestination(String invalidCase) {
		switch (invalidCase) {
			case "type" -> ReflectionTestUtils.setField(destination, "accountType", AccountType.SYSTEM);
			case "suspended" -> ReflectionTestUtils.setField(destination, "status", AccountStatus.SUSPENDED);
			case "closed" -> ReflectionTestUtils.setField(destination, "status", AccountStatus.CLOSED);
			case "currency" -> ReflectionTestUtils.setField(destination, "currency", "USD");
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		stubAccounts();
		stubSourceOwner();

		assertHttpStatus(HttpStatus.CONFLICT);
		assertUnchangedBalances();

		verifyNoInteractions(transactions, entries, outboxService);
	}

	@Test
	@DisplayName("인증 재원이 부족하면 503이며 거래·원장·이벤트를 생성하지 않는다")
	void rejectsInsufficientFunds() {
		source.debit(100L);

		stubAccounts();
		stubSourceOwner();

		assertHttpStatus(HttpStatus.SERVICE_UNAVAILABLE);

		assertThat(source.getBalance()).isZero();
		assertThat(destination.getBalance()).isZero();

		verifyNoInteractions(transactions, entries, outboxService);
	}

	@Test
	@DisplayName("입금 잔액 한도 초과는 출금과 이벤트 생성 전에 거부한다")
	void rejectsDestinationOverflowBeforeDebit() {
		destination.credit(Long.MAX_VALUE);

		stubAccounts();
		stubSourceOwner();

		assertHttpStatus(HttpStatus.CONFLICT);

		assertThat(source.getBalance()).isEqualTo(100L);
		assertThat(destination.getBalance()).isEqualTo(Long.MAX_VALUE);

		verifyNoInteractions(transactions, entries, outboxService);
	}

	@Test
	@DisplayName("거래 최초 저장 실패 시 잔액을 변경하지 않고 이벤트도 생성하지 않는다")
	void propagatesInitialTransactionSaveFailure() {
		stubAccounts();
		stubSourceOwner();

		IllegalStateException failure = new IllegalStateException("테스트 거래 저장 실패");

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> transfer(ClientService.FARM)).isSameAs(failure);

		assertUnchangedBalances();
		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("성공 상태 저장 실패를 전파하고 원장과 이벤트를 생성하지 않는다")
	void propagatesCompletedTransactionSaveFailure() {
		stubAccounts();
		stubSourceOwner();

		IllegalStateException failure = new IllegalStateException("테스트 성공 상태 저장 실패");

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);
			ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
			return transaction;
		}).thenThrow(failure);

		assertThatThrownBy(() -> transfer(ClientService.FARM)).isSameAs(failure);

		verify(transactions, times(2)).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("원장 저장 실패를 전파하고 outbox를 호출하지 않는다")
	void propagatesEntrySaveFailure() {
		stubAccounts();
		stubSourceOwner();
		stubTransactionSave();

		IllegalStateException failure = new IllegalStateException("테스트 원장 저장 실패");

		when(entries.saveAllAndFlush(anyList())).thenThrow(failure);

		assertThatThrownBy(() -> transfer(ClientService.FARM)).isSameAs(failure);

		verifyNoInteractions(outboxService);
	}

	@Test
	@DisplayName("outbox 저장 시 완료된 1원 거래를 전달하고 저장 실패를 그대로 전파한다")
	void propagatesOutboxSaveFailure() {
		stubAccounts();
		stubSourceOwner();
		stubTransactionSave();

		IllegalStateException failure = new IllegalStateException("테스트 outbox 저장 실패");

		doAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);

			assertThat(transaction.getId()).isEqualTo(TRANSACTION_ID);
			assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
			assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.ONE_WON_VERIFICATION);
			assertThat(transaction.getAmount()).isEqualTo(1L);
			assertThat(transaction.getCompletedAt()).isEqualTo(TestFixtures.nowUtc());

			throw failure;
		}).when(outboxService).recordSucceeded(any(BankTransaction.class));

		assertThatThrownBy(() -> transfer(ClientService.FARM)).isSameAs(failure);

		InOrder writeOrder = inOrder(transactions, entries, outboxService);

		writeOrder.verify(transactions, times(2)).saveAndFlush(any(BankTransaction.class));

		writeOrder.verify(entries).saveAllAndFlush(anyList());

		writeOrder.verify(outboxService).recordSucceeded(any(BankTransaction.class));

		writeOrder.verifyNoMoreInteractions();
	}

	@Test
	@DisplayName("원뱅킹 서비스 코드는 외부 서비스 인증 입금에 사용할 수 없다")
	void rejectsUnsupportedClient() {
		assertThatThrownBy(() -> transfer(ClientService.WONBANK)).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(accounts, customers, transactions, entries, outboxService);
	}

	private BankTransaction transfer(ClientService clientService) {
		return service.transfer(clientService, VERIFICATION_REF, CUSTOMER_ID, destination.getId(), DEPOSITOR_NAME);
	}

	private void assertHttpStatus(HttpStatus expected) {
		assertThatThrownBy(() -> transfer(ClientService.FARM)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(expected));
	}

	private void assertUnchangedBalances() {
		assertThat(source.getBalance()).isEqualTo(100L);
		assertThat(destination.getBalance()).isZero();
	}

	private void stubAccounts() {
		when(accounts.findTargetByAccountRef(SOURCE_REF)).thenReturn(Optional.of(new Target(source.getId())));

		when(accounts.findForBalanceChangeById(source.getId())).thenReturn(Optional.of(source));

		when(accounts.findForBalanceChangeById(destination.getId())).thenReturn(Optional.of(destination));
	}

	private void stubSourceOwner() {
		when(customers.findById(SOURCE_CUSTOMER_ID)).thenReturn(Optional.of(sourceOwner));
	}

	private void stubTransactionSave() {
		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction transaction = invocation.getArgument(0);

			if (transaction.getId() == null) {
				ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
			}

			return transaction;
		});
	}

	private OneWonTransferService newService(String sourceAccountRef) {
		return new OneWonTransferService(accounts, customers, transactions, entries, outboxService, TestFixtures.CLOCK,
			sourceAccountRef);
	}

	private record Target(Long id) implements TransferTarget {

		@Override
		public Long getId() {
			return id;
		}
	}
}