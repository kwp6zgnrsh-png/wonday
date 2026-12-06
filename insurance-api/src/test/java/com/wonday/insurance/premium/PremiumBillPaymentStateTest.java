package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.wonday.insurance.premium.PremiumBill.Status;

/* kwp6zgnrsh */
@DisplayName("보험료 수납 선점·복구·완료 상태 전이 단위 테스트")
class PremiumBillPaymentStateTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String MEMBER_ID = "7";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TRANSACTION_REF = "44444444-4444-4444-8444-444444444444";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	private static final String FIRST_TOKEN = "66666666-6666-4666-8666-666666666666";

	private static final String SECOND_TOKEN = "77777777-7777-4777-8777-777777777777";

	private static final String OTHER_REF = "88888888-8888-4888-8888-888888888888";

	@Test
	@DisplayName("수납 시작 시 요청 스냅샷과 선점 정보를 고정한다")
	void startsPayment() {
		PremiumBill bill = readyBill();

		start(bill);

		assertThat(bill.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(bill.getExternalMemberId()).isEqualTo(MEMBER_ID);
		assertThat(bill.getSourceAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(bill.getGrantRef()).isEqualTo(GRANT_REF);
		assertThat(bill.getRequestedAt()).isEqualTo(NOW);
		assertThat(bill.getLeaseToken()).isEqualTo(FIRST_TOKEN);
		assertThat(bill.getLeaseUntil()).isEqualTo(NOW.plusSeconds(60));
		assertThat(bill.getTransactionRef()).isNull();
		assertThat(bill.getNextAttemptAt()).isNull();
		assertThat(bill.getLastErrorCode()).isNull();
	}

	@Test
	@DisplayName("납부 예정일 이전에는 시작하지 못한다")
	void rejectsEarlyPayment() {
		PremiumBill bill = PremiumBill.create(42L, new PremiumBillScheduleItem(1, 11_600L, NOW.plusDays(1)),
			NOW.minusDays(1));

		assertThatThrownBy(() -> start(bill)).isInstanceOf(IllegalStateException.class);

		assertThat(bill.getStatus()).isEqualTo(Status.READY);
		assertThat(bill.getRequestedAt()).isNull();
		assertThat(bill.getLeaseToken()).isNull();
	}

	@Test
	@DisplayName("처리 중인 청구를 새 계좌와 동의로 덮어쓰지 못한다")
	void rejectsSecondStart() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(() -> bill.startPayment(MEMBER_ID, OTHER_REF, OTHER_REF, SECOND_TOKEN, NOW.plusSeconds(120),
			NOW.plusSeconds(1))).isInstanceOf(IllegalStateException.class);

		assertOriginalSnapshot(bill);
		assertThat(bill.getLeaseToken()).isEqualTo(FIRST_TOKEN);
	}

	@Test
	@DisplayName("잘못된 입력은 청구 상태를 부분 변경하지 않는다")
	void rejectsInvalidInputWithoutMutation() {
		PremiumBill bill = readyBill();

		assertThatThrownBy(() -> bill.startPayment(MEMBER_ID, ACCOUNT_REF, "invalid", FIRST_TOKEN, NOW.plusSeconds(60),
			NOW)).isInstanceOf(IllegalArgumentException.class);

		assertThat(bill.getStatus()).isEqualTo(Status.READY);
		assertThat(bill.getExternalMemberId()).isNull();
		assertThat(bill.getSourceAccountRef()).isNull();
		assertThat(bill.getRequestedAt()).isNull();
		assertThat(bill.getLeaseToken()).isNull();
	}

	@Test
	@DisplayName("선점 만료 전에는 다른 작업자가 인계받을 수 없다")
	void rejectsRecoveryWhileLeaseActive() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(
			() -> bill.claimForRecovery(SECOND_TOKEN, NOW.plusSeconds(120), NOW.plusSeconds(59))).isInstanceOf(
			IllegalStateException.class);

		assertThat(bill.getLeaseToken()).isEqualTo(FIRST_TOKEN);
	}

	@Test
	@DisplayName("선점 만료 시각부터 인계받되 원래 요청을 유지한다")
	void recoversExpiredLease() {
		PremiumBill bill = confirmingBill();

		bill.claimForRecovery(SECOND_TOKEN, NOW.plusSeconds(120), NOW.plusSeconds(60));

		assertThat(bill.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(bill.getLeaseToken()).isEqualTo(SECOND_TOKEN);
		assertThat(bill.getLeaseUntil()).isEqualTo(NOW.plusSeconds(120));
		assertOriginalSnapshot(bill);
	}

	@Test
	@DisplayName("선점 인계 시 이전 작업자의 토큰을 재사용하지 못한다")
	void rejectsReusedLeaseToken() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(
			() -> bill.claimForRecovery(FIRST_TOKEN, NOW.plusSeconds(120), NOW.plusSeconds(60))).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("현재 작업자는 일치하는 성공 결과를 PAID로 확정한다")
	void completesPayment() {
		PremiumBill bill = confirmingBill();

		bill.completePayment(FIRST_TOKEN, receipt(), NOW.plusSeconds(20));

		assertThat(bill.getStatus()).isEqualTo(Status.PAID);
		assertThat(bill.getTransactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(bill.getInsurerAccountRef()).isEqualTo(INSURER_REF);
		assertThat(bill.getCompletedAt()).isEqualTo(NOW.plusSeconds(10));
		assertThat(bill.getLeaseToken()).isNull();
		assertThat(bill.getLeaseUntil()).isNull();
		assertThat(bill.getNextAttemptAt()).isNull();
		assertThat(bill.getLastErrorCode()).isNull();
		assertOriginalSnapshot(bill);
	}

	@Test
	@DisplayName("동일 성공 결과의 재반영은 기존 완료 정보와 변경 시각을 유지한다")
	void acceptsIdenticalCompletionAgain() {
		PremiumBill bill = confirmingBill();

		bill.completePayment(FIRST_TOKEN, receipt(), NOW.plusSeconds(20));

		LocalDateTime updatedAt = bill.getUpdatedAt();

		// 이미 PAID인 동일 결과는 선점 만료 후에도 변경 없이 반환한다.
		bill.completePayment(FIRST_TOKEN, receipt(), NOW.plusSeconds(90));

		assertThat(bill.getTransactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(bill.getCompletedAt()).isEqualTo(NOW.plusSeconds(10));
		assertThat(bill.getUpdatedAt()).isEqualTo(updatedAt);
	}

	@Test
	@DisplayName("완료된 청구를 다른 거래 결과로 변경하지 못한다")
	void rejectsConflictingCompletion() {
		PremiumBill bill = confirmingBill();

		bill.completePayment(FIRST_TOKEN, receipt(), NOW.plusSeconds(20));

		PremiumPaymentReceipt other = new PremiumPaymentReceipt(42L, 1L, OTHER_REF, ACCOUNT_REF, INSURER_REF, 11_600L,
			"KRW", NOW.plusSeconds(10));

		assertThatThrownBy(() -> bill.completePayment(FIRST_TOKEN, other, NOW.plusSeconds(30))).isInstanceOf(
			IllegalStateException.class);

		assertThat(bill.getTransactionRef()).isEqualTo(TRANSACTION_REF);
	}

	@ParameterizedTest
	@MethodSource("mismatchedReceipts")
	@DisplayName("계약·회차·금액·출금 계좌가 다른 완료 결과는 거절한다")
	void rejectsMismatchedReceipt(PremiumPaymentReceipt receipt) {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(() -> bill.completePayment(FIRST_TOKEN, receipt, NOW.plusSeconds(20))).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(bill.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(bill.getTransactionRef()).isNull();
	}

	static Stream<Arguments> mismatchedReceipts() {
		return Stream.of(Arguments.of(receipt(43L, 1L, 11_600L, ACCOUNT_REF)),
			Arguments.of(receipt(42L, 2L, 11_600L, ACCOUNT_REF)), Arguments.of(receipt(42L, 1L, 11_601L, ACCOUNT_REF)),
			Arguments.of(receipt(42L, 1L, 11_600L, OTHER_REF)));
	}

	@Test
	@DisplayName("선점이 만료된 작업자는 성공 결과를 반영하지 못한다")
	void rejectsCompletionAtLeaseExpiration() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(() -> bill.completePayment(FIRST_TOKEN, receipt(), NOW.plusSeconds(60))).isInstanceOf(
			IllegalStateException.class);

		assertThat(bill.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(bill.getTransactionRef()).isNull();
	}

	@Test
	@DisplayName("새 작업자에게 인계된 뒤 이전 작업자의 완료 처리를 차단한다")
	void rejectsPreviousWorkerAfterRecovery() {
		PremiumBill bill = confirmingBill();

		bill.claimForRecovery(SECOND_TOKEN, NOW.plusSeconds(120), NOW.plusSeconds(60));

		assertThatThrownBy(() -> bill.completePayment(FIRST_TOKEN, receipt(), NOW.plusSeconds(61))).isInstanceOf(
			IllegalStateException.class);

		bill.completePayment(SECOND_TOKEN, receipt(), NOW.plusSeconds(62));

		assertThat(bill.getStatus()).isEqualTo(Status.PAID);
	}

	@Test
	@DisplayName("응답 불명은 요청을 유지하고 재확인 시각을 예약한다")
	void defersConfirmation() {
		PremiumBill bill = confirmingBill();

		bill.deferConfirmation(FIRST_TOKEN, "WONBANK_TIMEOUT", NOW.plusSeconds(30), NOW.plusSeconds(10));

		assertThat(bill.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(bill.getLastErrorCode()).isEqualTo("WONBANK_TIMEOUT");
		assertThat(bill.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(30));
		assertThat(bill.getLeaseToken()).isNull();
		assertThat(bill.getLeaseUntil()).isNull();
		assertOriginalSnapshot(bill);

		assertThatThrownBy(
			() -> bill.claimForRecovery(SECOND_TOKEN, NOW.plusSeconds(90), NOW.plusSeconds(29))).isInstanceOf(
			IllegalStateException.class);

		bill.claimForRecovery(SECOND_TOKEN, NOW.plusSeconds(90), NOW.plusSeconds(30));

		assertThat(bill.getLeaseToken()).isEqualTo(SECOND_TOKEN);
		assertThat(bill.getNextAttemptAt()).isNull();

		bill.completePayment(SECOND_TOKEN, receipt(), NOW.plusSeconds(31));

		assertThat(bill.getStatus()).isEqualTo(Status.PAID);
		assertThat(bill.getLastErrorCode()).isNull();
	}

	@Test
	@DisplayName("현재 시각 이전으로 재확인을 예약하면 상태를 변경하지 않는다")
	void rejectsInvalidRetryTime() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(() -> bill.deferConfirmation(FIRST_TOKEN, "WONBANK_TIMEOUT", NOW.plusSeconds(10),
			NOW.plusSeconds(10))).isInstanceOf(IllegalArgumentException.class);

		assertThat(bill.getLeaseToken()).isEqualTo(FIRST_TOKEN);
		assertThat(bill.getNextAttemptAt()).isNull();
		assertThat(bill.getLastErrorCode()).isNull();
	}

	private PremiumBill readyBill() {
		return PremiumBill.create(42L, new PremiumBillScheduleItem(1, 11_600L, NOW.minusDays(1)), NOW.minusDays(1));
	}

	private PremiumBill confirmingBill() {
		PremiumBill bill = readyBill();
		start(bill);
		return bill;
	}

	private void start(PremiumBill bill) {
		bill.startPayment(MEMBER_ID, ACCOUNT_REF, GRANT_REF, FIRST_TOKEN, NOW.plusSeconds(60), NOW);
	}

	private static PremiumPaymentReceipt receipt() {
		return receipt(42L, 1L, 11_600L, ACCOUNT_REF);
	}

	private static PremiumPaymentReceipt receipt(long contractId, long installment, long amount,
		String sourceAccountRef) {
		return new PremiumPaymentReceipt(contractId, installment, TRANSACTION_REF, sourceAccountRef, INSURER_REF,
			amount, "KRW", NOW.plusSeconds(10));
	}

	private void assertOriginalSnapshot(PremiumBill bill) {
		assertThat(bill.getExternalMemberId()).isEqualTo(MEMBER_ID);
		assertThat(bill.getSourceAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(bill.getGrantRef()).isEqualTo(GRANT_REF);
		assertThat(bill.getRequestedAt()).isEqualTo(NOW);
	}
}