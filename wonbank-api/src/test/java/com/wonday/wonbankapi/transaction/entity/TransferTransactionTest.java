package com.wonday.wonbankapi.transaction.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

@DisplayName("일반 이체 거래 단위 테스트")
class TransferTransactionTest {

	private static final String TRANSFER_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final Long SOURCE_ID = 101L;
	private static final Long DESTINATION_ID = 102L;

	private static final LocalDateTime NOW_UTC = LocalDateTime.of(2026, 12, 3, 0, 0, 0, 123456789);

	@Test
	@DisplayName("WONBANK 일반 이체 요청을 생성한다")
	void createsTransferTransaction() {
		BankTransaction transaction = request();

		assertThat(transaction.getId()).isNull();
		assertThat(transaction.getTransactionRef()).isNotBlank();

		assertThatCode(() -> UUID.fromString(transaction.getTransactionRef())).doesNotThrowAnyException();

		assertThat(transaction.getClientService()).isEqualTo(ClientService.WONBANK);
		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.TRANSFER);
		assertThat(transaction.getBusinessReference()).isEqualTo(TRANSFER_REF);

		assertThat(transaction.getSourceAccountId()).isEqualTo(SOURCE_ID);
		assertThat(transaction.getDestinationAccountId()).isEqualTo(DESTINATION_ID);

		assertThat(transaction.getAmount()).isEqualTo(1_000L);
		assertThat(transaction.getCurrency()).isEqualTo("KRW");
		assertThat(transaction.getDepositorName()).isEqualTo("테스트 송금인");

		assertThat(transaction.getStatus()).isEqualTo(Status.REQUESTED);
		assertThat(transaction.getFailureCode()).isNull();
		assertThat(transaction.getCompletedAt()).isNull();
		assertThat(transaction.getDebitGrantId()).isNull();
		assertThat(transaction.getReversalOfTransactionId()).isNull();

		assertThat(transaction.getRequestedAt()).isEqualTo(NOW_UTC.withNano(123456000));
	}

	@Test
	@DisplayName("같은 업무 참조값으로 생성해도 개별 거래 참조값은 새로 발급한다")
	void generatesDistinctTransactionReferences() {
		BankTransaction first = request();
		BankTransaction second = request();

		assertThat(first.getBusinessReference()).isEqualTo(second.getBusinessReference());
		assertThat(first.getTransactionRef()).isNotEqualTo(second.getTransactionRef());
	}

	@Test
	@DisplayName("대문자 UUID는 소문자 표준 형식으로 저장한다")
	void normalizesTransferReference() {
		BankTransaction transaction = BankTransaction.requestTransfer(TRANSFER_REF.toUpperCase(Locale.ROOT), SOURCE_ID,
			DESTINATION_ID, 1_000L, "테스트 송금인", NOW_UTC);

		assertThat(transaction.getBusinessReference()).isEqualTo(TRANSFER_REF);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "invalid-reference", "1-1-1-1-1"})
	@DisplayName("올바른 UUID가 아닌 이체 참조값은 거절한다")
	void rejectsInvalidTransferReference(String transferRef) {
		assertThatThrownBy(
			() -> BankTransaction.requestTransfer(transferRef, SOURCE_ID, DESTINATION_ID, 1_000L, "테스트 송금인",
				NOW_UTC)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@MethodSource("invalidAccountIds")
	@DisplayName("출금 또는 입금 계좌 ID가 유효하지 않으면 거절한다")
	void rejectsInvalidAccountIds(Long sourceId, Long destinationId) {
		assertThatThrownBy(
			() -> BankTransaction.requestTransfer(TRANSFER_REF, sourceId, destinationId, 1_000L, "테스트 송금인",
				NOW_UTC)).isInstanceOf(IllegalArgumentException.class);
	}

	static Stream<Arguments> invalidAccountIds() {
		return Stream.of(Arguments.of(null, DESTINATION_ID), Arguments.of(0L, DESTINATION_ID),
			Arguments.of(-1L, DESTINATION_ID), Arguments.of(SOURCE_ID, null), Arguments.of(SOURCE_ID, 0L),
			Arguments.of(SOURCE_ID, -1L));
	}

	@Test
	@DisplayName("같은 계좌 사이의 이체는 거절한다")
	void rejectsSameAccountTransfer() {
		assertThatThrownBy(() -> BankTransaction.requestTransfer(TRANSFER_REF, SOURCE_ID, SOURCE_ID, 1_000L, "테스트 송금인",
			NOW_UTC)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
	@DisplayName("이체 금액이 양수가 아니면 거절한다")
	void rejectsNonPositiveAmount(long amount) {
		assertThatThrownBy(
			() -> BankTransaction.requestTransfer(TRANSFER_REF, SOURCE_ID, DESTINATION_ID, amount, "테스트 송금인",
				NOW_UTC)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "\t\n"})
	@DisplayName("입금자명이 없거나 공백뿐이면 거절한다")
	void rejectsMissingDepositorName(String depositorName) {
		assertThatThrownBy(
			() -> BankTransaction.requestTransfer(TRANSFER_REF, SOURCE_ID, DESTINATION_ID, 1_000L, depositorName,
				NOW_UTC)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("입금자명의 앞뒤 공백을 제거한다")
	void stripsDepositorName() {
		BankTransaction transaction = BankTransaction.requestTransfer(TRANSFER_REF, SOURCE_ID, DESTINATION_ID, 1_000L,
			"  테스트 송금인  ", NOW_UTC);

		assertThat(transaction.getDepositorName()).isEqualTo("테스트 송금인");
	}

	@Test
	@DisplayName("입금자명은 100자까지 허용한다")
	void acceptsMaximumLengthDepositorName() {
		String name = "가".repeat(100);

		BankTransaction transaction = BankTransaction.requestTransfer(TRANSFER_REF, SOURCE_ID, DESTINATION_ID, 1_000L,
			name, NOW_UTC);

		assertThat(transaction.getDepositorName()).isEqualTo(name);
	}

	@Test
	@DisplayName("입금자명이 100자를 초과하면 거절한다")
	void rejectsTooLongDepositorName() {
		assertThatThrownBy(
			() -> BankTransaction.requestTransfer(TRANSFER_REF, SOURCE_ID, DESTINATION_ID, 1_000L, "가".repeat(101),
				NOW_UTC)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("거래 시각이 없으면 거절한다")
	void rejectsMissingRequestedAt() {
		assertThatThrownBy(
			() -> BankTransaction.requestTransfer(TRANSFER_REF, SOURCE_ID, DESTINATION_ID, 1_000L, "테스트 송금인",
				null)).isInstanceOf(NullPointerException.class);
	}

	@Test
	@DisplayName("성공한 이체의 출금과 입금 원장은 금액 합계가 0이다")
	void successfulTransferCreatesBalancedEntries() {
		BankTransaction transaction = request();

		ReflectionTestUtils.setField(transaction, "id", 501L);

		transaction.markProcessing();
		transaction.succeed(NOW_UTC.plusSeconds(1));

		BankEntry debit = BankEntry.debit(transaction, transaction.getCompletedAt());
		BankEntry credit = BankEntry.credit(transaction, transaction.getCompletedAt());

		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);

		assertThat(debit.getTransactionId()).isEqualTo(501L);
		assertThat(debit.getEntryNo()).isEqualTo(1);
		assertThat(debit.getAccountId()).isEqualTo(SOURCE_ID);
		assertThat(debit.getAmountSigned()).isEqualTo(-1_000L);

		assertThat(credit.getTransactionId()).isEqualTo(501L);
		assertThat(credit.getEntryNo()).isEqualTo(2);
		assertThat(credit.getAccountId()).isEqualTo(DESTINATION_ID);
		assertThat(credit.getAmountSigned()).isEqualTo(1_000L);

		assertThat(debit.getAmountSigned() + credit.getAmountSigned()).isZero();
	}

	private BankTransaction request() {
		return BankTransaction.requestTransfer(TRANSFER_REF, SOURCE_ID, DESTINATION_ID, 1_000L, "테스트 송금인", NOW_UTC);
	}
}