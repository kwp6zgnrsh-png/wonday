package com.wonday.wonbankapi.account.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.dto.AccountTransactionPageResponse;
import com.wonday.wonbankapi.account.dto.AccountTransactionResponse;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository.TransactionHistoryRow;

@ExtendWith(MockitoExtension.class)
@DisplayName("본인 계좌 거래 내역 조회")
class AccountTransactionQueryServiceTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final Long ACCOUNT_ID = 100L;

	private static final String ACCOUNT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final LocalDateTime NOW = TestFixtures.nowUtc();

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private BankEntryRepository entries;

	private AccountTransactionQueryService service;
	private BankAccount account;

	@BeforeEach
	void setUp() {
		service = new AccountTransactionQueryService(customers, accounts, entries);

		account = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);
		ReflectionTestUtils.setField(account, "accountRef", ACCOUNT_REF);
	}

	@Test
	@DisplayName("거래가 없으면 빈 목록과 다음 페이지 없음 정보를 반환한다")
	void returnsEmptyHistory() {
		stubOwnedAccount();
		stubHistory(null, 20, List.of());

		AccountTransactionPageResponse result = query(null, 20);

		assertThat(result.transactions()).isEmpty();
		assertThat(result.hasNext()).isFalse();
		assertThat(result.nextCursor()).isNull();
	}

	@Test
	@DisplayName("한 건 더 조회되면 요청 개수만 반환하고 마지막 항목을 다음 커서로 사용한다")
	void returnsNextCursorWhenMoreHistoryExists() {
		stubOwnedAccount();
		stubHistory(null, 2, List.of(row(300L), row(200L), row(100L)));

		AccountTransactionPageResponse result = query(null, 2);

		assertThat(result.transactions()).extracting(AccountTransactionResponse::entryId).containsExactly(300L, 200L);

		assertThat(result.hasNext()).isTrue();
		assertThat(result.nextCursor()).isEqualTo(200L);

		verify(entries).findHistory(ACCOUNT_ID, CUSTOMER_ID, null, Status.SUCCEEDED, PageRequest.of(0, 3));
	}

	@Test
	@DisplayName("조회 결과가 요청 개수와 같으면 다음 페이지가 없는 것으로 처리한다")
	void returnsNoCursorAtExactPageSize() {
		stubOwnedAccount();
		stubHistory(null, 2, List.of(row(300L), row(200L)));

		AccountTransactionPageResponse result = query(null, 2);

		assertThat(result.transactions()).hasSize(2);
		assertThat(result.hasNext()).isFalse();
		assertThat(result.nextCursor()).isNull();
	}

	@Test
	@DisplayName("다음 페이지 커서를 본인 계좌 조회 조건에 전달한다")
	void passesCursorToHistoryQuery() {
		stubOwnedAccount();
		stubHistory(200L, 2, List.of(row(100L)));

		AccountTransactionPageResponse result = query(200L, 2);

		assertThat(result.transactions()).extracting(AccountTransactionResponse::entryId).containsExactly(100L);

		verify(entries).findHistory(ACCOUNT_ID, CUSTOMER_ID, 200L, Status.SUCCEEDED, PageRequest.of(0, 3));
	}

	@ParameterizedTest
	@ValueSource(longs = {1L, -1L})
	@DisplayName("입출금 부호와 입금자명을 유지하고 기록 시각을 한국 시간으로 변환한다")
	void mapsHistoryFields(long amountSigned) {
		HistoryRow history = new HistoryRow(300L, "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
			TransactionType.ONE_WON_VERIFICATION, amountSigned, "KRW", "원뱅킹000123", NOW);

		stubOwnedAccount();
		stubHistory(null, 20, List.of(history));

		AccountTransactionResponse transaction = query(null, 20).transactions().getFirst();

		assertThat(transaction.entryId()).isEqualTo(history.entryId());
		assertThat(transaction.transactionRef()).isEqualTo(history.transactionRef());
		assertThat(transaction.transactionType()).isEqualTo(TransactionType.ONE_WON_VERIFICATION);
		assertThat(transaction.amountSigned()).isEqualTo(amountSigned);
		assertThat(transaction.currency()).isEqualTo("KRW");
		assertThat(transaction.depositorName()).isEqualTo("원뱅킹000123");

		assertThat(transaction.recordedAt()).isEqualTo(
			NOW.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
		assertThat(transaction.recordedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
	}

	@Test
	@DisplayName("입금자명이 없는 기존 거래도 조회할 수 있다")
	void allowsMissingDepositorName() {
		HistoryRow history = new HistoryRow(300L, "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", TransactionType.TRANSFER,
			1000L, "KRW", null, NOW);

		stubOwnedAccount();
		stubHistory(null, 20, List.of(history));

		assertThat(query(null, 20).transactions().getFirst().depositorName()).isNull();
	}

	@Test
	@DisplayName("대문자 계좌 참조값은 소문자로 정규화하여 조회한다")
	void normalizesAccountReference() {
		stubOwnedAccount();
		stubHistory(null, 20, List.of());

		service.findMyTransactions(CUSTOMER_ID, "AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA", null, 20);

		verify(accounts).findByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID);
	}

	@Test
	@DisplayName("고객이 없으면 401이며 계좌와 거래를 조회하지 않는다")
	void rejectsMissingCustomer() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

		assertHttpStatus(ACCOUNT_REF, null, 20, HttpStatus.UNAUTHORIZED);

		verifyNoInteractions(accounts, entries);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객은 403이며 거래를 조회하지 않는다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		when(customers.findById(CUSTOMER_ID)).thenReturn(
			Optional.of(TestFixtures.customer(CUSTOMER_ID, status, CustomerType.INDIVIDUAL)));

		assertHttpStatus(ACCOUNT_REF, null, 20, HttpStatus.FORBIDDEN);

		verifyNoInteractions(accounts, entries);
	}

	@Test
	@DisplayName("본인 계좌 조회 결과가 없으면 404이며 원장을 조회하지 않는다")
	void rejectsMissingOrUnownedAccount() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.of(TestFixtures.customer(CUSTOMER_ID)));

		when(accounts.findByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID)).thenReturn(Optional.empty());

		assertHttpStatus(ACCOUNT_REF, null, 20, HttpStatus.NOT_FOUND);

		verifyNoInteractions(entries);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("본인 정지·폐쇄 계좌의 과거 거래 내역도 조회할 수 있다")
	void allowsHistoryForInactiveAccount(AccountStatus status) {
		ReflectionTestUtils.setField(account, "status", status);

		stubOwnedAccount();
		stubHistory(null, 20, List.of(row(300L)));

		assertThat(query(null, 20).transactions()).extracting(AccountTransactionResponse::entryId)
			.containsExactly(300L);
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 100})
	@DisplayName("조회 개수의 최소·최대 경계값을 허용한다")
	void acceptsPageSizeBoundaries(int size) {
		stubOwnedAccount();
		stubHistory(null, size, List.of());

		assertThat(query(null, size).transactions()).isEmpty();

		verify(entries).findHistory(ACCOUNT_ID, CUSTOMER_ID, null, Status.SUCCEEDED, PageRequest.of(0, size + 1));
	}

	@ParameterizedTest
	@ValueSource(ints = {-1, 0, 101, Integer.MAX_VALUE})
	@DisplayName("조회 개수가 범위를 벗어나면 DB 조회 전에 400으로 거부한다")
	void rejectsInvalidSize(int size) {
		assertHttpStatus(ACCOUNT_REF, null, size, HttpStatus.BAD_REQUEST);

		verifyNoInteractions(customers, accounts, entries);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
	@DisplayName("커서가 양수가 아니면 DB 조회 전에 400으로 거부한다")
	void rejectsInvalidCursor(long cursor) {
		assertHttpStatus(ACCOUNT_REF, cursor, 20, HttpStatus.BAD_REQUEST);

		verifyNoInteractions(customers, accounts, entries);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"invalid", "1-1-1-1-1", " aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
		"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa "})
	@DisplayName("잘못된 계좌 UUID는 DB 조회 전에 400으로 거부한다")
	void rejectsInvalidAccountReference(String accountRef) {
		assertHttpStatus(accountRef, null, 20, HttpStatus.BAD_REQUEST);

		verifyNoInteractions(customers, accounts, entries);
	}

	private AccountTransactionPageResponse query(Long cursor, int size) {
		return service.findMyTransactions(CUSTOMER_ID, ACCOUNT_REF, cursor, size);
	}

	private void assertHttpStatus(String accountRef, Long cursor, int size, HttpStatus expected) {
		assertThatThrownBy(
			() -> service.findMyTransactions(CUSTOMER_ID, accountRef, cursor, size)).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode()).isEqualTo(expected));
	}

	private void stubOwnedAccount() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.of(TestFixtures.customer(CUSTOMER_ID)));

		when(accounts.findByAccountRefAndCustomerId(ACCOUNT_REF, CUSTOMER_ID)).thenReturn(Optional.of(account));
	}

	private void stubHistory(Long cursor, int size, List<TransactionHistoryRow> rows) {
		when(entries.findHistory(ACCOUNT_ID, CUSTOMER_ID, cursor, Status.SUCCEEDED,
			PageRequest.of(0, size + 1))).thenReturn(rows);
	}

	private HistoryRow row(long entryId) {
		return new HistoryRow(entryId, new UUID(0L, entryId).toString(), TransactionType.ONE_WON_VERIFICATION, 1L,
			"KRW", "원뱅킹000123", NOW);
	}

	private record HistoryRow(Long entryId, String transactionRef, TransactionType transactionType, long amountSigned,
							  String currency, String depositorName, LocalDateTime recordedAt)
		implements TransactionHistoryRow {

		@Override
		public Long getEntryId() {
			return entryId;
		}

		@Override
		public String getTransactionRef() {
			return transactionRef;
		}

		@Override
		public TransactionType getTransactionType() {
			return transactionType;
		}

		@Override
		public long getAmountSigned() {
			return amountSigned;
		}

		@Override
		public String getCurrency() {
			return currency;
		}

		@Override
		public String getDepositorName() {
			return depositorName;
		}

		@Override
		public LocalDateTime getRecordedAt() {
			return recordedAt;
		}
	}
}