package com.wonday.wonbankapi.transaction.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

@DisplayName("모의 자금 공급 거래 단위 테스트")
class MockFundingTransactionTest {

	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";

	private static final LocalDateTime NOW_UTC = LocalDateTime.of(2026, 12, 2, 0, 0, 0, 123456789);

	@Test
	@DisplayName("출금 계좌 없이 WONBANK 모의 자금 공급 거래를 생성한다")
	void createsMockFundingTransaction() {
		BankTransaction transaction = request();

		assertThat(transaction.getId()).isNull();
		assertThat(transaction.getTransactionRef()).isNotBlank();

		assertThatCode(() -> UUID.fromString(transaction.getTransactionRef())).doesNotThrowAnyException();

		assertThat(transaction.getClientService()).isEqualTo(ClientService.WONBANK);
		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.MOCK_FUNDING);
		assertThat(transaction.getBusinessReference()).isEqualTo(FUNDING_REF);

		assertThat(transaction.getSourceAccountId()).isNull();
		assertThat(transaction.getDestinationAccountId()).isEqualTo(101L);
		assertThat(transaction.getDebitGrantId()).isNull();
		assertThat(transaction.getReversalOfTransactionId()).isNull();

		assertThat(transaction.getCurrency()).isEqualTo("KRW");
		assertThat(transaction.getAmount()).isEqualTo(10_000L);
		assertThat(transaction.getDepositorName()).isEqualTo("모의 자금 공급");
		assertThat(transaction.getStatus()).isEqualTo(Status.REQUESTED);
		assertThat(transaction.getCompletedAt()).isNull();
		assertThat(transaction.getFailureCode()).isNull();

		assertThat(transaction.getRequestedAt()).isEqualTo(NOW_UTC.withNano(123456000));
	}

	@Test
	@DisplayName("같은 공급 참조값을 사용해도 개별 거래 참조값은 새로 생성한다")
	void generatesNewTransactionReference() {
		BankTransaction first = request();
		BankTransaction second = request();

		assertThat(first.getBusinessReference()).isEqualTo(second.getBusinessReference());
		assertThat(first.getTransactionRef()).isNotEqualTo(second.getTransactionRef());
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "invalid-reference", "1-1-1-1-1"})
	@DisplayName("공급 참조값이 올바른 UUID가 아니면 거절한다")
	void rejectsInvalidFundingReference(String fundingRef) {
		assertThatThrownBy(() -> BankTransaction.requestMockFunding(fundingRef, 101L, 10_000L, NOW_UTC)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("입금 계좌 ID가 없거나 양수가 아니면 거절한다")
	void rejectsInvalidDestinationAccount(Long accountId) {
		assertThatThrownBy(
			() -> BankTransaction.requestMockFunding(FUNDING_REF, accountId, 10_000L, NOW_UTC)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
	@DisplayName("공급 금액이 양수가 아니면 거절한다")
	void rejectsInvalidAmount(long amount) {
		assertThatThrownBy(() -> BankTransaction.requestMockFunding(FUNDING_REF, 101L, amount, NOW_UTC)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("거래 시각이 없으면 거절한다")
	void rejectsMissingRequestedAt() {
		assertThatThrownBy(() -> BankTransaction.requestMockFunding(FUNDING_REF, 101L, 10_000L, null)).isInstanceOf(
			NullPointerException.class);
	}

	@Test
	@DisplayName("모의 자금 공급 거래도 처리 중 상태를 거쳐 성공할 수 있다")
	void completesTransaction() {
		BankTransaction transaction = request();

		transaction.markProcessing();

		assertThat(transaction.getStatus()).isEqualTo(Status.PROCESSING);

		transaction.succeed(NOW_UTC.plusSeconds(1));

		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.getCompletedAt()).isEqualTo(NOW_UTC.plusSeconds(1).withNano(123456000));

		assertThatThrownBy(() -> transaction.succeed(NOW_UTC.plusSeconds(2))).isInstanceOf(IllegalStateException.class);
	}

	private BankTransaction request() {
		return BankTransaction.requestMockFunding(FUNDING_REF, 101L, 10_000L, NOW_UTC);
	}
}