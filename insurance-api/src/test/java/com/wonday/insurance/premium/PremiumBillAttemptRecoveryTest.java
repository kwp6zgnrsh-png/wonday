package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/* kwp6zgnrsh */
@DisplayName("보험료 청구의 새 출금 시도 전환 단위 테스트")
class PremiumBillAttemptRecoveryTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String SOURCE_REF = "22222222-2222-4222-8222-222222222222";

	private static final String OLD_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String NEW_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String OLD_TOKEN = "55555555-5555-4555-8555-555555555555";

	private static final String NEW_TOKEN = "66666666-6666-4666-8666-666666666666";

	@Test
	@DisplayName("최초 청구의 출금 시도 번호는 1번이다")
	void startsWithFirstAttemptNumber() {
		PremiumBill bill = readyBill();

		assertThat(bill.getPaymentAttemptNumber()).isEqualTo(1L);
	}

	@Test
	@DisplayName("이전 시도 정리와 새 동의 확인 후 다음 시도의 READY 상태로 전환한다")
	void reopensForNextAttempt() {
		PremiumBill bill = confirmingBill();
		LocalDateTime changedAt = NOW.plusSeconds(1);

		bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT, changedAt);

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.READY);
		assertThat(bill.getPaymentAttemptNumber()).isEqualTo(2L);

		assertThat(bill.getExternalMemberId()).isNull();
		assertThat(bill.getSourceAccountRef()).isNull();
		assertThat(bill.getGrantRef()).isNull();
		assertThat(bill.getRequestedAt()).isNull();
		assertThat(bill.getLeaseToken()).isNull();
		assertThat(bill.getLeaseUntil()).isNull();
		assertThat(bill.getNextAttemptAt()).isNull();
		assertThat(bill.getLastErrorCode()).isNull();

		assertThat(bill.getTransactionRef()).isNull();
		assertThat(bill.getInsurerAccountRef()).isNull();
		assertThat(bill.getCompletedAt()).isNull();

		assertThat(bill.getContractId()).isEqualTo(42L);
		assertThat(bill.getInstallmentNumber()).isEqualTo(1);
		assertThat(bill.getAmount()).isEqualTo(11_600L);
		assertThat(bill.getCurrency()).isEqualTo("KRW");
		assertThat(bill.getDueAt()).isEqualTo(NOW.minusMinutes(1));
		assertThat(bill.getUpdatedAt()).isEqualTo(changedAt);
	}

	@Test
	@DisplayName("다음 시도의 납부를 시작해도 증가한 시도 번호를 유지한다")
	void startsNewPaymentWithAdvancedAttemptNumber() {
		PremiumBill bill = confirmingBill();

		bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT, NOW.plusSeconds(1));

		bill.startPayment("7", SOURCE_REF, NEW_GRANT, NEW_TOKEN, NOW.plusSeconds(62), NOW.plusSeconds(2));

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.CONFIRMING);

		assertThat(bill.getPaymentAttemptNumber()).isEqualTo(2L);
		assertThat(bill.getGrantRef()).isEqualTo(NEW_GRANT);
		assertThat(bill.getLeaseToken()).isEqualTo(NEW_TOKEN);
		assertThat(bill.getRequestedAt()).isEqualTo(NOW.plusSeconds(2));
	}

	@Test
	@DisplayName("이전 작업자의 토큰으로 새 시도를 열 수 없다")
	void rejectsDifferentLeaseToken() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(
			() -> bill.reopenWithNextAttempt(NEW_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalStateException.class);

		assertOriginalRequestPreserved(bill);
	}

	@Test
	@DisplayName("선점 만료 시각부터는 새 시도로 전환할 수 없다")
	void rejectsExpiredLease() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(() -> bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT,
			NOW.plusSeconds(60))).isInstanceOf(IllegalStateException.class);

		assertOriginalRequestPreserved(bill);
	}

	@Test
	@DisplayName("정리 응답의 이전 시도 번호가 현재 청구와 다르면 거절한다")
	void rejectsDifferentExpectedAttemptNumber() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(
			() -> bill.reopenWithNextAttempt(OLD_TOKEN, 2L, 3L, OLD_GRANT, NEW_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalStateException.class);

		assertOriginalRequestPreserved(bill);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, 1L, 3L, -1L, Long.MAX_VALUE})
	@DisplayName("바로 다음 번호가 아닌 시도로 전환할 수 없다")
	void rejectsInvalidNextAttemptNumber(long nextAttemptNumber) {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(() -> bill.reopenWithNextAttempt(OLD_TOKEN, 1L, nextAttemptNumber, OLD_GRANT, NEW_GRANT,
			NOW.plusSeconds(1))).isInstanceOf(IllegalArgumentException.class);

		assertOriginalRequestPreserved(bill);
	}

	@Test
	@DisplayName("정리한 이전 동의가 청구 스냅샷과 다르면 거절한다")
	void rejectsDifferentPreviousGrant() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(
			() -> bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, NEW_GRANT, "77777777-7777-4777-8777-777777777777",
				NOW.plusSeconds(1))).isInstanceOf(IllegalStateException.class);

		assertOriginalRequestPreserved(bill);
	}

	@Test
	@DisplayName("새 동의가 이전 동의와 같으면 재납부 상태로 전환하지 않는다")
	void rejectsSameGrantAsReplacement() {
		PremiumBill bill = confirmingBill();

		assertThatThrownBy(
			() -> bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, OLD_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalArgumentException.class);

		assertOriginalRequestPreserved(bill);
	}

	@Test
	@DisplayName("아직 출금하지 않은 READY 청구에는 정리 결과를 반영하지 않는다")
	void rejectsReadyBill() {
		PremiumBill bill = readyBill();

		assertThatThrownBy(() -> bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT, NOW)).isInstanceOf(
			IllegalStateException.class);

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.READY);
		assertThat(bill.getPaymentAttemptNumber()).isEqualTo(1L);
		assertThat(bill.getRequestedAt()).isNull();
	}

	@Test
	@DisplayName("같은 정리 결과를 두 번 적용해 시도 번호를 다시 올릴 수 없다")
	void rejectsRepeatedStateTransition() {
		PremiumBill bill = confirmingBill();

		bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT, NOW.plusSeconds(1));

		assertThatThrownBy(
			() -> bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT, NOW.plusSeconds(2))).isInstanceOf(
			IllegalStateException.class);

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.READY);
		assertThat(bill.getPaymentAttemptNumber()).isEqualTo(2L);
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW.plusSeconds(1));
	}

	@Test
	@DisplayName("새 시도 시작 후 이전 시도의 정리 응답이 늦게 와도 변경하지 않는다")
	void rejectsLateResolutionAfterNewAttemptStarted() {
		PremiumBill bill = confirmingBill();

		bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT, NOW.plusSeconds(1));

		bill.startPayment("7", SOURCE_REF, NEW_GRANT, NEW_TOKEN, NOW.plusSeconds(62), NOW.plusSeconds(2));

		assertThatThrownBy(
			() -> bill.reopenWithNextAttempt(OLD_TOKEN, 1L, 2L, OLD_GRANT, NEW_GRANT, NOW.plusSeconds(3))).isInstanceOf(
			IllegalStateException.class);

		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.CONFIRMING);
		assertThat(bill.getPaymentAttemptNumber()).isEqualTo(2L);
		assertThat(bill.getGrantRef()).isEqualTo(NEW_GRANT);
		assertThat(bill.getLeaseToken()).isEqualTo(NEW_TOKEN);
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW.plusSeconds(2));
	}

	private PremiumBill readyBill() {
		return PremiumBill.create(42L, new PremiumBillScheduleItem(1, 11_600L, NOW.minusMinutes(1)), NOW.minusDays(1));
	}

	private PremiumBill confirmingBill() {
		PremiumBill bill = readyBill();

		bill.startPayment("7", SOURCE_REF, OLD_GRANT, OLD_TOKEN, NOW.plusSeconds(60), NOW);

		return bill;
	}

	private void assertOriginalRequestPreserved(PremiumBill bill) {
		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.CONFIRMING);

		assertThat(bill.getPaymentAttemptNumber()).isEqualTo(1L);
		assertThat(bill.getExternalMemberId()).isEqualTo("7");
		assertThat(bill.getSourceAccountRef()).isEqualTo(SOURCE_REF);
		assertThat(bill.getGrantRef()).isEqualTo(OLD_GRANT);
		assertThat(bill.getRequestedAt()).isEqualTo(NOW);
		assertThat(bill.getLeaseToken()).isEqualTo(OLD_TOKEN);
		assertThat(bill.getLeaseUntil()).isEqualTo(NOW.plusSeconds(60));
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW);
	}
}