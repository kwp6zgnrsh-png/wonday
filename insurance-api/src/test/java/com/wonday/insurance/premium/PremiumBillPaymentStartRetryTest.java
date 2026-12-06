package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/* kwp6zgnrsh */
@DisplayName("보험료 신규 출금 재시도 예약 단위 테스트")
class PremiumBillPaymentStartRetryTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String ERROR_CODE = "WONBANK_PREMIUM_ACCOUNT_REQUIRED";

	@Test
	@DisplayName("출금 전 실패는 READY 상태를 유지하면서 다음 시도 시각과 사유를 저장한다")
	void schedulesRetryWithoutStartingPayment() {
		PremiumBill bill = bill();
		LocalDateTime retryAt = NOW.plusMinutes(5);

		bill.deferPaymentStart(ERROR_CODE, retryAt, NOW);

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.READY);
		assertThat(bill.getNextAttemptAt()).isEqualTo(retryAt);
		assertThat(bill.getLastErrorCode()).isEqualTo(ERROR_CODE);
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW);

		assertNoPaymentRequest(bill);
	}

	@Test
	@DisplayName("이미 미래로 예약된 재시도 시각과 사유는 중복 예약으로 변경하지 않는다")
	void preservesExistingFutureReservation() {
		PremiumBill bill = bill();
		LocalDateTime firstRetryAt = NOW.plusMinutes(5);

		bill.deferPaymentStart(ERROR_CODE, firstRetryAt, NOW);

		LocalDateTime updatedAt = bill.getUpdatedAt();

		bill.deferPaymentStart("WONBANK_ACCOUNT_GRANT_EXPIRED", NOW.plusMinutes(10), NOW.plusSeconds(30));

		assertThat(bill.getNextAttemptAt()).isEqualTo(firstRetryAt);
		assertThat(bill.getLastErrorCode()).isEqualTo(ERROR_CODE);
		assertThat(bill.getUpdatedAt()).isEqualTo(updatedAt);

		assertNoPaymentRequest(bill);
	}

	@Test
	@DisplayName("기존 예약 시각이 도래하면 새로운 시각과 사유로 재예약한다")
	void reschedulesWhenPreviousRetryBecomesDue() {
		PremiumBill bill = bill();
		LocalDateTime firstRetryAt = NOW.plusMinutes(5);

		bill.deferPaymentStart(ERROR_CODE, firstRetryAt, NOW);

		LocalDateTime nextRetryAt = firstRetryAt.plusMinutes(5);

		bill.deferPaymentStart("WONBANK_ACCOUNT_GRANT_EXPIRED", nextRetryAt, firstRetryAt);

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.READY);
		assertThat(bill.getNextAttemptAt()).isEqualTo(nextRetryAt);
		assertThat(bill.getLastErrorCode()).isEqualTo("WONBANK_ACCOUNT_GRANT_EXPIRED");
		assertThat(bill.getUpdatedAt()).isEqualTo(firstRetryAt);

		assertNoPaymentRequest(bill);
	}

	@Test
	@DisplayName("납부 예정일 이전에는 재시도를 예약하지 않는다")
	void rejectsReservationBeforeDueDate() {
		PremiumBill bill = PremiumBill.create(42L, new PremiumBillScheduleItem(1, 11_600L, NOW.plusDays(1)),
			NOW.minusDays(1));

		assertThatThrownBy(() -> bill.deferPaymentStart(ERROR_CODE, NOW.plusMinutes(5), NOW)).isInstanceOf(
			IllegalStateException.class);

		assertUnscheduled(bill);
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW.minusDays(1));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "lower_case", "ERROR-CODE", " ERROR", "오류",
		"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"})
	@DisplayName("잘못된 사유 코드는 청구를 변경하지 않고 거절한다")
	void rejectsInvalidErrorCode(String errorCode) {
		PremiumBill bill = bill();

		assertThatThrownBy(() -> bill.deferPaymentStart(errorCode, NOW.plusMinutes(5), NOW)).isInstanceOf(
			IllegalArgumentException.class);

		assertUnscheduled(bill);
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW.minusDays(1));
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L})
	@DisplayName("현재와 같거나 이전인 재시도 시각은 거절한다")
	void rejectsNonFutureRetryTime(long seconds) {
		PremiumBill bill = bill();

		assertThatThrownBy(() -> bill.deferPaymentStart(ERROR_CODE, NOW.plusSeconds(seconds), NOW)).isInstanceOf(
			IllegalArgumentException.class);

		assertUnscheduled(bill);
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW.minusDays(1));
	}

	@Test
	@DisplayName("재시도 시각은 MySQL 저장 정밀도인 마이크로초로 절삭한다")
	void truncatesRetryTimeToMicroseconds() {
		PremiumBill bill = bill();

		bill.deferPaymentStart(ERROR_CODE, NOW.plusMinutes(5).withNano(123_456_789), NOW);

		assertThat(bill.getNextAttemptAt()).isEqualTo(NOW.plusMinutes(5).withNano(123_456_000));
	}

	@Test
	@DisplayName("MySQL 저장 범위를 벗어난 재시도 시각은 거절한다")
	void rejectsRetryTimeOutsideDatabaseRange() {
		PremiumBill bill = bill();

		assertThatThrownBy(
			() -> bill.deferPaymentStart(ERROR_CODE, LocalDateTime.of(10000, 1, 1, 0, 0), NOW)).isInstanceOf(
			IllegalArgumentException.class);

		assertUnscheduled(bill);
	}

	@Test
	@DisplayName("이미 출금을 시작한 청구는 신규 출금 재예약으로 변경하지 않는다")
	void rejectsConfirmingBillWithoutChangingOriginalRequest() {
		PremiumBill bill = bill();

		String accountRef = "22222222-2222-4222-8222-222222222222";
		String grantRef = "33333333-3333-4333-8333-333333333333";
		String leaseToken = "66666666-6666-4666-8666-666666666666";

		bill.startPayment("7", accountRef, grantRef, leaseToken, NOW.plusSeconds(60), NOW);

		assertThatThrownBy(() -> bill.deferPaymentStart(ERROR_CODE, NOW.plusMinutes(5), NOW)).isInstanceOf(
			IllegalStateException.class);

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.CONFIRMING);
		assertThat(bill.getExternalMemberId()).isEqualTo("7");
		assertThat(bill.getSourceAccountRef()).isEqualTo(accountRef);
		assertThat(bill.getGrantRef()).isEqualTo(grantRef);
		assertThat(bill.getRequestedAt()).isEqualTo(NOW);
		assertThat(bill.getLeaseToken()).isEqualTo(leaseToken);
		assertThat(bill.getLeaseUntil()).isEqualTo(NOW.plusSeconds(60));

		assertThat(bill.getNextAttemptAt()).isNull();
		assertThat(bill.getLastErrorCode()).isNull();
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("재시도 예정 시각 전에는 실제 출금을 시작할 수 없다")
	void preventsPaymentBeforeRetryTime() {
		PremiumBill bill = bill();

		bill.deferPaymentStart(ERROR_CODE, NOW.plusMinutes(5), NOW);

		assertThatThrownBy(() -> startPayment(bill, NOW.plusMinutes(1))).isInstanceOf(IllegalStateException.class);

		assertThat(bill.getNextAttemptAt()).isEqualTo(NOW.plusMinutes(5));
		assertNoPaymentRequest(bill);
	}

	@Test
	@DisplayName("재시도 예정 시각에 출금을 시작하면 예약과 오류 사유를 지운다")
	void clearsRetryReservationWhenPaymentStarts() {
		PremiumBill bill = bill();
		LocalDateTime retryAt = NOW.plusMinutes(5);

		bill.deferPaymentStart(ERROR_CODE, retryAt, NOW);

		startPayment(bill, retryAt);

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.CONFIRMING);
		assertThat(bill.getRequestedAt()).isEqualTo(retryAt);
		assertThat(bill.getNextAttemptAt()).isNull();
		assertThat(bill.getLastErrorCode()).isNull();
	}

	private PremiumBill bill() {
		return PremiumBill.create(42L, new PremiumBillScheduleItem(1, 11_600L, NOW.minusDays(1)), NOW.minusDays(1));
	}

	private void startPayment(PremiumBill bill, LocalDateTime now) {
		bill.startPayment("7", "22222222-2222-4222-8222-222222222222", "33333333-3333-4333-8333-333333333333",
			"66666666-6666-4666-8666-666666666666", now.plusSeconds(60), now);
	}

	private void assertUnscheduled(PremiumBill bill) {
		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.READY);
		assertThat(bill.getNextAttemptAt()).isNull();
		assertThat(bill.getLastErrorCode()).isNull();

		assertNoPaymentRequest(bill);
	}

	private void assertNoPaymentRequest(PremiumBill bill) {
		assertThat(bill.getExternalMemberId()).isNull();
		assertThat(bill.getSourceAccountRef()).isNull();
		assertThat(bill.getGrantRef()).isNull();
		assertThat(bill.getRequestedAt()).isNull();
		assertThat(bill.getLeaseToken()).isNull();
		assertThat(bill.getLeaseUntil()).isNull();
		assertThat(bill.getTransactionRef()).isNull();
		assertThat(bill.getInsurerAccountRef()).isNull();
		assertThat(bill.getCompletedAt()).isNull();
	}
}