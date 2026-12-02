package com.wonday.wonbankapi.transaction.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;

@DisplayName("모의 자금 공급 원장 단위 테스트")
class MockFundingEntryTest {

	private static final String FUNDING_REF =
		"11111111-2222-4333-8444-555555555555";

	private static final LocalDateTime NOW_UTC =
		LocalDateTime.of(2026, 12, 2, 0, 0, 0, 123456789);

	@Test
	@DisplayName("성공한 모의 자금 공급 거래의 입금 원장을 생성한다")
	void createsCreditEntry() {
		BankTransaction transaction = succeededTransaction();

		BankEntry entry = BankEntry.credit(
			transaction,
			NOW_UTC.plusSeconds(1)
		);

		assertThat(entry.getId()).isNull();
		assertThat(entry.getTransactionId()).isEqualTo(501L);
		assertThat(entry.getEntryNo()).isEqualTo(2);
		assertThat(entry.getAccountId()).isEqualTo(101L);
		assertThat(entry.getCurrency()).isEqualTo("KRW");
		assertThat(entry.getAmountSigned()).isEqualTo(10_000L);
		assertThat(entry.getRecordedAt())
			.isEqualTo(NOW_UTC.plusSeconds(1).withNano(123456000));
	}

	@Test
	@DisplayName("모의 자금 공급에는 출금 원장을 생성할 수 없다")
	void rejectsDebitEntry() {
		BankTransaction transaction = succeededTransaction();

		assertThatThrownBy(
			() -> BankEntry.debit(transaction, NOW_UTC)
		).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("저장되지 않은 거래는 입금 원장을 생성할 수 없다")
	void rejectsUnsavedTransaction() {
		BankTransaction transaction = request();
		transaction.succeed(NOW_UTC);

		assertThatThrownBy(
			() -> BankEntry.credit(transaction, NOW_UTC)
		).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@EnumSource(
		value = Status.class,
		names = {"REQUESTED", "PROCESSING", "FAILED"}
	)
	@DisplayName("성공하지 않은 거래는 입금 원장을 생성할 수 없다")
	void rejectsUnsuccessfulTransaction(Status status) {
		BankTransaction transaction = request();

		ReflectionTestUtils.setField(transaction, "id", 501L);

		switch (status) {
			case REQUESTED -> {
				// 생성 직후 상태를 유지한다.
			}
			case PROCESSING -> transaction.markProcessing();
			case FAILED -> transaction.fail("TEST_FAILURE", NOW_UTC);
			default -> throw new IllegalArgumentException(status.name());
		}

		assertThatThrownBy(
			() -> BankEntry.credit(transaction, NOW_UTC)
		).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("모의 자금 공급에 출금 계좌가 지정되어 있으면 거절한다")
	void rejectsFundingWithSourceAccount() {
		BankTransaction transaction = succeededTransaction();

		ReflectionTestUtils.setField(
			transaction,
			"sourceAccountId",
			102L
		);

		assertThatThrownBy(
			() -> BankEntry.credit(transaction, NOW_UTC)
		).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@EnumSource(
		value = ClientService.class,
		names = {"FARM", "INSURANCE"}
	)
	@DisplayName("WONBANK 이외의 서비스가 생성한 모의 자금 공급은 거절한다")
	void rejectsExternalServiceFunding(ClientService clientService) {
		BankTransaction transaction = succeededTransaction();

		ReflectionTestUtils.setField(
			transaction,
			"clientService",
			clientService
		);

		assertThatThrownBy(
			() -> BankEntry.credit(transaction, NOW_UTC)
		).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"debitGrantId",
		"reversalOfTransactionId"
	})
	@DisplayName("모의 자금 공급에 출금 동의나 원거래가 지정되어 있으면 거절한다")
	void rejectsFundingWithGrantOrReversal(String fieldName) {
		BankTransaction transaction = succeededTransaction();

		ReflectionTestUtils.setField(transaction, fieldName, 301L);

		assertThatThrownBy(
			() -> BankEntry.credit(transaction, NOW_UTC)
		).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("입금 계좌가 없으면 원장을 생성하지 않는다")
	void rejectsMissingDestinationAccount() {
		BankTransaction transaction = succeededTransaction();

		ReflectionTestUtils.setField(
			transaction,
			"destinationAccountId",
			null
		);

		assertThatThrownBy(
			() -> BankEntry.credit(transaction, NOW_UTC)
		).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("거래 완료보다 이른 시각으로 원장을 기록할 수 없다")
	void rejectsRecordedAtBeforeCompletion() {
		BankTransaction transaction = succeededTransaction();

		assertThatThrownBy(
			() -> BankEntry.credit(
				transaction,
				NOW_UTC.minusSeconds(1)
			)
		).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("원장 기록 시각이 없으면 거절한다")
	void rejectsMissingRecordedAt() {
		BankTransaction transaction = succeededTransaction();

		assertThatThrownBy(
			() -> BankEntry.credit(transaction, null)
		).isInstanceOf(NullPointerException.class);
	}

	@Test
	@DisplayName("기존 1원 인증 거래는 출금과 입금 원장을 모두 생성한다")
	void preservesOneWonTransferEntries() {
		BankTransaction transaction =
			BankTransaction.requestOneWonVerification(
				ClientService.FARM,
				FUNDING_REF,
				102L,
				101L,
				"원뱅킹123456",
				NOW_UTC
			);

		ReflectionTestUtils.setField(transaction, "id", 502L);
		transaction.succeed(NOW_UTC);

		BankEntry debit = BankEntry.debit(transaction, NOW_UTC);
		BankEntry credit = BankEntry.credit(transaction, NOW_UTC);

		assertThat(debit.getEntryNo()).isEqualTo(1);
		assertThat(debit.getAccountId()).isEqualTo(102L);
		assertThat(debit.getAmountSigned()).isEqualTo(-1L);

		assertThat(credit.getEntryNo()).isEqualTo(2);
		assertThat(credit.getAccountId()).isEqualTo(101L);
		assertThat(credit.getAmountSigned()).isEqualTo(1L);

		assertThat(
			debit.getAmountSigned() + credit.getAmountSigned()
		).isZero();
	}

	@Test
	@DisplayName("일반 거래는 출금 계좌가 없으면 입금 원장도 생성하지 않는다")
	void rejectsNormalTransactionWithoutSourceAccount() {
		BankTransaction transaction =
			BankTransaction.requestOneWonVerification(
				ClientService.FARM,
				FUNDING_REF,
				102L,
				101L,
				"원뱅킹123456",
				NOW_UTC
			);

		ReflectionTestUtils.setField(transaction, "id", 502L);
		transaction.succeed(NOW_UTC);

		ReflectionTestUtils.setField(
			transaction,
			"sourceAccountId",
			null
		);

		assertThatThrownBy(
			() -> BankEntry.credit(transaction, NOW_UTC)
		).isInstanceOf(IllegalArgumentException.class);
	}

	private BankTransaction request() {
		return BankTransaction.requestMockFunding(
			FUNDING_REF,
			101L,
			10_000L,
			NOW_UTC
		);
	}

	private BankTransaction succeededTransaction() {
		BankTransaction transaction = request();

		ReflectionTestUtils.setField(transaction, "id", 501L);
		transaction.succeed(NOW_UTC);

		return transaction;
	}
}