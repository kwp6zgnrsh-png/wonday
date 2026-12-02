package com.wonday.wonbankapi.transaction.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

@DisplayName("은행 거래 상태와 1원 인증 거래")
class BankTransactionTest {

	private static final String VERIFICATION_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String DEPOSITOR_NAME = "원뱅킹123456";

	private static final LocalDateTime NOW = TestFixtures.nowUtc();

	@Test
	@DisplayName("1원 인증 거래는 금액 1원과 지정한 계좌·입금자명으로 생성된다")
	void createsOneWonTransaction() {
		BankTransaction transaction = newTransaction();

		assertThat(transaction.getClientService()).isEqualTo(ClientService.FARM);
		assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.ONE_WON_VERIFICATION);
		assertThat(transaction.getBusinessReference()).isEqualTo(VERIFICATION_REF);
		assertThat(transaction.getSourceAccountId()).isEqualTo(1L);
		assertThat(transaction.getDestinationAccountId()).isEqualTo(2L);
		assertThat(transaction.getCurrency()).isEqualTo("KRW");
		assertThat(transaction.getAmount()).isEqualTo(1L);
		assertThat(transaction.getDepositorName()).isEqualTo(DEPOSITOR_NAME);
		assertThat(transaction.getStatus()).isEqualTo(Status.REQUESTED);
		assertThat(transaction.getRequestedAt()).isEqualTo(NOW);

		assertThat(transaction.getCompletedAt()).isNull();
		assertThat(transaction.getFailureCode()).isNull();
		assertThat(transaction.getDebitGrantId()).isNull();
		assertThat(transaction.getReversalOfTransactionId()).isNull();

		assertThat(UUID.fromString(transaction.getTransactionRef()).toString()).isEqualTo(
			transaction.getTransactionRef());
	}

	@Test
	@DisplayName("인증 참조값을 소문자 UUID로 정규화한다")
	void normalizesVerificationReference() {
		BankTransaction transaction = BankTransaction.requestOneWonVerification(ClientService.FARM,
			"AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA", 1L, 2L, DEPOSITOR_NAME, NOW);

		assertThat(transaction.getBusinessReference()).isEqualTo(VERIFICATION_REF);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("출금·입금 계좌 ID는 필수이며 양수여야 한다")
	void rejectsInvalidAccountIds(Long accountId) {
		assertThatThrownBy(
			() -> BankTransaction.requestOneWonVerification(ClientService.FARM, VERIFICATION_REF, accountId, 2L,
				DEPOSITOR_NAME, NOW)).isInstanceOf(IllegalArgumentException.class);

		assertThatThrownBy(
			() -> BankTransaction.requestOneWonVerification(ClientService.FARM, VERIFICATION_REF, 1L, accountId,
				DEPOSITOR_NAME, NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("출금 계좌와 입금 계좌가 같으면 거부한다")
	void rejectsSameAccount() {
		assertThatThrownBy(() -> BankTransaction.requestOneWonVerification(ClientService.FARM, VERIFICATION_REF, 1L, 1L,
			DEPOSITOR_NAME, NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"invalid", "1-1-1-1-1"})
	@DisplayName("올바른 UUID 형식이 아닌 인증 참조값은 거부한다")
	void rejectsInvalidVerificationReference(String reference) {
		assertThatThrownBy(
			() -> BankTransaction.requestOneWonVerification(ClientService.FARM, reference, 1L, 2L, DEPOSITOR_NAME,
				NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"원뱅킹12345", "원뱅킹1234567", "원뱅킹ABCDEF", "다른은행123456", "원뱅킹123456 "})
	@DisplayName("입금자명은 원뱅킹과 숫자 6자리 형식이어야 한다")
	void rejectsInvalidDepositorName(String depositorName) {
		assertThatThrownBy(
			() -> BankTransaction.requestOneWonVerification(ClientService.FARM, VERIFICATION_REF, 1L, 2L, depositorName,
				NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("요청 또는 처리 중 거래를 성공으로 종료할 수 있다")
	void succeedsUnfinishedTransaction(boolean processing) {
		BankTransaction transaction = newTransaction();

		if (processing) {
			transaction.markProcessing();
			assertThat(transaction.getStatus()).isEqualTo(Status.PROCESSING);
		}

		transaction.succeed(NOW.plusSeconds(1));

		assertThat(transaction.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.getCompletedAt()).isEqualTo(NOW.plusSeconds(1));
		assertThat(transaction.getFailureCode()).isNull();
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("요청 또는 처리 중 거래를 실패 코드와 함께 종료할 수 있다")
	void failsUnfinishedTransaction(boolean processing) {
		BankTransaction transaction = newTransaction();

		if (processing) {
			transaction.markProcessing();
		}

		transaction.fail("INSUFFICIENT_BALANCE", NOW.plusSeconds(1));

		assertThat(transaction.getStatus()).isEqualTo(Status.FAILED);
		assertThat(transaction.getFailureCode()).isEqualTo("INSUFFICIENT_BALANCE");
		assertThat(transaction.getCompletedAt()).isEqualTo(NOW.plusSeconds(1));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("성공·실패로 종료된 거래의 상태와 결과를 덮어쓸 수 없다")
	void rejectsChangesAfterCompletion(boolean succeeded) {
		BankTransaction transaction = newTransaction();
		LocalDateTime completedAt = NOW.plusSeconds(1);

		if (succeeded) {
			transaction.succeed(completedAt);
		} else {
			transaction.fail("TEST_FAILURE", completedAt);
		}

		Status originalStatus = transaction.getStatus();
		String originalFailureCode = transaction.getFailureCode();

		assertThatThrownBy(transaction::markProcessing).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> transaction.succeed(NOW.plusSeconds(2))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> transaction.fail("OTHER_FAILURE", NOW.plusSeconds(2))).isInstanceOf(
			IllegalStateException.class);

		assertThat(transaction.getStatus()).isEqualTo(originalStatus);
		assertThat(transaction.getFailureCode()).isEqualTo(originalFailureCode);
		assertThat(transaction.getCompletedAt()).isEqualTo(completedAt);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("요청보다 이른 완료 시각은 거부하고 거래를 종료하지 않는다")
	void rejectsEarlierCompletion(boolean succeeded) {
		BankTransaction transaction = newTransaction();
		LocalDateTime earlier = NOW.minusSeconds(1);

		assertThatThrownBy(() -> {
			if (succeeded) {
				transaction.succeed(earlier);
			} else {
				transaction.fail("TEST_FAILURE", earlier);
			}
		}).isInstanceOf(IllegalArgumentException.class);

		assertThat(transaction.getStatus()).isEqualTo(Status.REQUESTED);
		assertThat(transaction.getCompletedAt()).isNull();
		assertThat(transaction.getFailureCode()).isNull();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "FAIL CODE", "실패코드"})
	@DisplayName("잘못된 실패 코드는 거부하고 거래 상태를 유지한다")
	void rejectsInvalidFailureCode(String failureCode) {
		BankTransaction transaction = newTransaction();

		assertThatThrownBy(() -> transaction.fail(failureCode, NOW)).isInstanceOf(IllegalArgumentException.class);

		assertThat(transaction.getStatus()).isEqualTo(Status.REQUESTED);
		assertThat(transaction.getFailureCode()).isNull();
		assertThat(transaction.getCompletedAt()).isNull();
	}

	@Test
	@DisplayName("실패 코드 64자를 허용하고 65자는 거부한다")
	void validatesFailureCodeLength() {
		BankTransaction accepted = newTransaction();
		accepted.fail("A".repeat(64), NOW);

		assertThat(accepted.getFailureCode()).hasSize(64);

		BankTransaction rejected = newTransaction();

		assertThatThrownBy(() -> rejected.fail("A".repeat(65), NOW)).isInstanceOf(IllegalArgumentException.class);
		assertThat(rejected.getStatus()).isEqualTo(Status.REQUESTED);
	}

	@Test
	@DisplayName("요청·완료 시각을 마이크로초 정밀도로 저장한다")
	void truncatesTimeToMicroseconds() {
		BankTransaction transaction = BankTransaction.requestOneWonVerification(ClientService.FARM, VERIFICATION_REF,
			1L, 2L, DEPOSITOR_NAME, NOW.plusNanos(789));

		transaction.succeed(NOW.plusSeconds(1).plusNanos(789));

		assertThat(transaction.getRequestedAt()).isEqualTo(NOW);
		assertThat(transaction.getCompletedAt()).isEqualTo(NOW.plusSeconds(1));
	}

	private BankTransaction newTransaction() {
		return BankTransaction.requestOneWonVerification(ClientService.FARM, VERIFICATION_REF, 1L, 2L, DEPOSITOR_NAME,
			NOW);
	}
}