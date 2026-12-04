package com.wonday.wonbankapi.transfer.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository.TransferResultRow;
import com.wonday.wonbankapi.transfer.dto.TransferResultResponse;

@ExtendWith(MockitoExtension.class)
@DisplayName("개인 이체 결과 조회 서비스 단위 테스트")
class TransferQueryServiceTest {

	private static final Long CUSTOMER_ID = 20L;

	private static final String TRANSFER_REF =
		"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String TRANSACTION_REF =
		"bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String SOURCE_REF =
		"cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa";

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankTransactionRepository transactions;

	private TransferQueryService service;
	private BankCustomer customer;
	private LocalDateTime requestedAt;

	@BeforeEach
	void setUp() {
		service = new TransferQueryService(customers, transactions);
		customer = TestFixtures.customer(CUSTOMER_ID);
		requestedAt = TestFixtures.nowUtc();
	}

	@Test
	@DisplayName("본인 출금 거래 조건으로 조회하고 성공 결과를 한국 시간대로 반환한다")
	void returnsOwnedTransferResult() {
		stubCustomer();

		LocalDateTime completedAt = requestedAt.plusSeconds(3);
		TransferResultRow row = row(Status.SUCCEEDED, completedAt, null);

		stubResult(row);

		TransferResultResponse response =
			service.findMyTransfer(CUSTOMER_ID, TRANSFER_REF);

		assertThat(response.transferRef()).isEqualTo(TRANSFER_REF);
		assertThat(response.transactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(response.sourceAccountRef()).isEqualTo(SOURCE_REF);
		assertThat(response.destinationBankCode()).isEqualTo("020");
		assertThat(response.destinationLastFour()).isEqualTo("6789");
		assertThat(response.amount()).isEqualTo(1_000L);
		assertThat(response.currency()).isEqualTo("KRW");
		assertThat(response.status()).isEqualTo(Status.SUCCEEDED);
		assertThat(response.failureCode()).isNull();

		assertThat(response.requestedAt().getOffset())
			.isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.requestedAt().toInstant())
			.isEqualTo(requestedAt.toInstant(ZoneOffset.UTC));

		assertThat(response.completedAt()).isNotNull();
		assertThat(response.completedAt().getOffset())
			.isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.completedAt().toInstant())
			.isEqualTo(completedAt.toInstant(ZoneOffset.UTC));

		InOrder order = inOrder(customers, transactions);

		order.verify(customers).findById(CUSTOMER_ID);
		order.verify(transactions).findOwnedTransferResult(
			CUSTOMER_ID,
			ClientService.WONBANK,
			TransactionType.TRANSFER,
			TRANSFER_REF
		);
		order.verifyNoMoreInteractions();
	}

	@Test
	@DisplayName("대문자 이체 UUID도 표준 소문자로 정규화하여 조회한다")
	void normalizesUppercaseReference() {
		stubCustomer();

		TransferResultRow row = row(
			Status.SUCCEEDED,
			requestedAt.plusSeconds(1),
			null
		);

		stubResult(row);

		service.findMyTransfer(
			CUSTOMER_ID,
			TRANSFER_REF.toUpperCase(Locale.ROOT)
		);

		verify(transactions).findOwnedTransferResult(
			CUSTOMER_ID,
			ClientService.WONBANK,
			TransactionType.TRANSFER,
			TRANSFER_REF
		);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"REQUESTED", "PROCESSING"})
	@DisplayName("조회된 거래에 완료 시각이 없으면 null을 유지한다")
	void preservesNullCompletionTime(Status status) {
		stubCustomer();

		TransferResultRow row = row(status, null, null);
		stubResult(row);

		TransferResultResponse response =
			service.findMyTransfer(CUSTOMER_ID, TRANSFER_REF);

		assertThat(response.status()).isEqualTo(status);
		assertThat(response.completedAt()).isNull();
		assertThat(response.failureCode()).isNull();
	}

	@Test
	@DisplayName("소유자 조건에 맞는 거래가 없으면 404를 반환한다")
	void rejectsMissingOrUnownedTransfer() {
		stubCustomer();

		when(transactions.findOwnedTransferResult(
			CUSTOMER_ID,
			ClientService.WONBANK,
			TransactionType.TRANSFER,
			TRANSFER_REF
		)).thenReturn(Optional.empty());

		assertHttpStatus(
			() -> service.findMyTransfer(CUSTOMER_ID, TRANSFER_REF),
			404
		);

		verify(transactions).findOwnedTransferResult(
			CUSTOMER_ID,
			ClientService.WONBANK,
			TransactionType.TRANSFER,
			TRANSFER_REF
		);
		verifyNoMoreInteractions(transactions);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {
		"",
		" ",
		"invalid",
		"1-1-1-1-1",
		"aaaaaaaabbbb4ccc8dddeeeeeeeeeeee",
		" aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
		"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee ",
		"gggggggg-bbbb-4ccc-8ddd-eeeeeeeeeeee"
	})
	@DisplayName("잘못된 이체 참조값은 거래 조회 전에 400으로 거절한다")
	void rejectsMalformedReference(String transferRef) {
		stubCustomer();

		assertHttpStatus(
			() -> service.findMyTransfer(CUSTOMER_ID, transferRef),
			400
		);

		verifyNoInteractions(transactions);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("고객 ID가 없거나 0 이하이면 DB 조회 전에 401로 거절한다")
	void rejectsInvalidCustomerId(Long customerId) {
		assertHttpStatus(
			() -> service.findMyTransfer(customerId, TRANSFER_REF),
			401
		);

		verifyNoInteractions(customers, transactions);
	}

	@Test
	@DisplayName("고객이 DB에 없으면 거래를 조회하지 않고 401로 거절한다")
	void rejectsMissingCustomer() {
		when(customers.findById(CUSTOMER_ID))
			.thenReturn(Optional.empty());

		assertHttpStatus(
			() -> service.findMyTransfer(CUSTOMER_ID, TRANSFER_REF),
			401
		);

		verifyNoInteractions(transactions);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·탈퇴한 고객은 거래 조회 전에 403으로 거절한다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		ReflectionTestUtils.setField(customer, "status", status);
		stubCustomer();

		assertHttpStatus(
			() -> service.findMyTransfer(CUSTOMER_ID, TRANSFER_REF),
			403
		);

		verifyNoInteractions(transactions);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("개인 고객이 아니면 개인 이체 결과 조회를 403으로 거절한다")
	void rejectsNonIndividualCustomer(CustomerType type) {
		ReflectionTestUtils.setField(customer, "customerType", type);
		stubCustomer();

		assertHttpStatus(
			() -> service.findMyTransfer(CUSTOMER_ID, TRANSFER_REF),
			403
		);

		verifyNoInteractions(transactions);
	}

	@Test
	@DisplayName("거래 조회 중 DB 오류가 발생하면 그대로 호출부에 전달한다")
	void propagatesDatabaseFailure() {
		stubCustomer();

		IllegalStateException failure =
			new IllegalStateException("테스트 이체 결과 조회 실패");

		when(transactions.findOwnedTransferResult(
			CUSTOMER_ID,
			ClientService.WONBANK,
			TransactionType.TRANSFER,
			TRANSFER_REF
		)).thenThrow(failure);

		assertThatThrownBy(() ->
			service.findMyTransfer(CUSTOMER_ID, TRANSFER_REF)
		).isSameAs(failure);
	}

	private void stubCustomer() {
		when(customers.findById(CUSTOMER_ID))
			.thenReturn(Optional.of(customer));
	}

	private void stubResult(TransferResultRow row) {
		when(transactions.findOwnedTransferResult(
			CUSTOMER_ID,
			ClientService.WONBANK,
			TransactionType.TRANSFER,
			TRANSFER_REF
		)).thenReturn(Optional.of(row));
	}

	private TransferResultRow row(
		Status status,
		LocalDateTime completedAt,
		String failureCode
	) {
		TransferResultRow row = mock(TransferResultRow.class);

		when(row.getTransferRef()).thenReturn(TRANSFER_REF);
		when(row.getTransactionRef()).thenReturn(TRANSACTION_REF);
		when(row.getSourceAccountRef()).thenReturn(SOURCE_REF);
		when(row.getDestinationBankCode()).thenReturn("020");
		when(row.getDestinationLastFour()).thenReturn("6789");
		when(row.getAmount()).thenReturn(1_000L);
		when(row.getCurrency()).thenReturn("KRW");
		when(row.getStatus()).thenReturn(status);
		when(row.getFailureCode()).thenReturn(failureCode);
		when(row.getRequestedAt()).thenReturn(requestedAt);
		when(row.getCompletedAt()).thenReturn(completedAt);

		return row;
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run)
			.isInstanceOfSatisfying(
				ResponseStatusException.class,
				exception ->
					assertThat(exception.getStatusCode().value())
						.isEqualTo(expectedStatus)
			);
	}
}