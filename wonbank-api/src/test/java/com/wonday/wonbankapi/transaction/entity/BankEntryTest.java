package com.wonday.wonbankapi.transaction.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;

@DisplayName("입출금 원장")
class BankEntryTest {

	private static final Long TRANSACTION_ID = 10L;
	private static final Long SOURCE_ACCOUNT_ID = 1L;
	private static final Long DESTINATION_ACCOUNT_ID = 2L;
	private static final LocalDateTime NOW = TestFixtures.nowUtc();

	@Test
	@DisplayName("출금 원장은 출금 계좌에 음수 금액과 순번 1을 기록한다")
	void createsDebitEntry() {
		BankTransaction transaction = savedSuccessfulTransaction();

		BankEntry entry = BankEntry.debit(transaction, NOW);

		assertThat(entry.getTransactionId()).isEqualTo(TRANSACTION_ID);
		assertThat(entry.getEntryNo()).isEqualTo(1);
		assertThat(entry.getAccountId()).isEqualTo(SOURCE_ACCOUNT_ID);
		assertThat(entry.getCurrency()).isEqualTo("KRW");
		assertThat(entry.getAmountSigned()).isEqualTo(-1L);
		assertThat(entry.getRecordedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("입금 원장은 입금 계좌에 양수 금액과 순번 2를 기록한다")
	void createsCreditEntry() {
		BankTransaction transaction = savedSuccessfulTransaction();

		BankEntry entry = BankEntry.credit(transaction, NOW);

		assertThat(entry.getTransactionId()).isEqualTo(TRANSACTION_ID);
		assertThat(entry.getEntryNo()).isEqualTo(2);
		assertThat(entry.getAccountId()).isEqualTo(DESTINATION_ACCOUNT_ID);
		assertThat(entry.getCurrency()).isEqualTo("KRW");
		assertThat(entry.getAmountSigned()).isEqualTo(1L);
		assertThat(entry.getRecordedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("같은 거래의 출금·입금 원장 합계는 0이다")
	void balancesDebitAndCredit() {
		BankTransaction transaction = savedSuccessfulTransaction();

		BankEntry debit = BankEntry.debit(transaction, NOW);
		BankEntry credit = BankEntry.credit(transaction, NOW);

		assertThat(debit.getAmountSigned() + credit.getAmountSigned()).isZero();

		assertThat(debit.getTransactionId()).isEqualTo(credit.getTransactionId());
		assertThat(debit.getAccountId()).isNotEqualTo(credit.getAccountId());
	}

	@Test
	@DisplayName("저장되지 않은 거래로는 원장을 생성할 수 없다")
	void rejectsUnsavedTransaction() {
		BankTransaction transaction = newTransaction();
		transaction.succeed(NOW);

		assertThatThrownBy(() -> BankEntry.debit(transaction, NOW)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> BankEntry.credit(transaction, NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"REQUESTED", "PROCESSING", "FAILED"})
	@DisplayName("성공하지 않은 거래로는 출금·입금 원장을 생성할 수 없다")
	void rejectsUnsuccessfulTransaction(Status status) {
		BankTransaction transaction = newTransaction();
		ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);

		switch (status) {
			case PROCESSING -> transaction.markProcessing();
			case FAILED -> transaction.fail("TEST_FAILURE", NOW);
			case REQUESTED -> {
			}
			default -> throw new IllegalArgumentException("잘못된 테스트 상태");
		}

		assertThatThrownBy(() -> BankEntry.debit(transaction, NOW)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> BankEntry.credit(transaction, NOW)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("거래 완료보다 이른 시각으로 원장을 기록할 수 없다")
	void rejectsEarlierRecordingTime() {
		BankTransaction transaction = savedSuccessfulTransaction();
		LocalDateTime earlier = NOW.minusSeconds(1);

		assertThatThrownBy(() -> BankEntry.debit(transaction, earlier)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> BankEntry.credit(transaction, earlier)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("원장 기록 시각을 마이크로초 정밀도로 저장한다")
	void truncatesRecordingTime() {
		BankTransaction transaction = savedSuccessfulTransaction();

		BankEntry entry = BankEntry.credit(transaction, NOW.plusNanos(789));

		assertThat(entry.getRecordedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("거래가 없으면 원장을 생성할 수 없다")
	void rejectsMissingTransaction() {
		assertThatThrownBy(() -> BankEntry.debit(null, NOW)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> BankEntry.credit(null, NOW)).isInstanceOf(NullPointerException.class);
	}

	@Test
	@DisplayName("기록 시각이 없으면 원장을 생성할 수 없다")
	void rejectsMissingRecordingTime() {
		BankTransaction transaction = savedSuccessfulTransaction();

		assertThatThrownBy(() -> BankEntry.debit(transaction, null)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> BankEntry.credit(transaction, null)).isInstanceOf(NullPointerException.class);
	}

	private BankTransaction savedSuccessfulTransaction() {
		BankTransaction transaction = newTransaction();
		ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
		transaction.succeed(NOW);

		return transaction;
	}

	private BankTransaction newTransaction() {
		return BankTransaction.requestOneWonVerification(ClientService.FARM, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
			SOURCE_ACCOUNT_ID, DESTINATION_ACCOUNT_ID, "원뱅킹123456", NOW.minusSeconds(1));
	}
}