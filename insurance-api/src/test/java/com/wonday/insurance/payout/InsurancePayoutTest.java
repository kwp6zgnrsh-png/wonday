package com.wonday.insurance.payout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.insurance.banking.WonbankClaimPayoutResponse;

/* kwp6zgnrsh */
@DisplayName("보험금 지급 상태 단위 테스트")
class InsurancePayoutTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 3, 0);

	private static final String ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String GRANT = "22222222-2222-4222-8222-222222222222";

	private static final String LEASE = "33333333-3333-4333-8333-333333333333";

	private static final String NEXT_LEASE = "44444444-4444-4444-8444-444444444444";

	private static final String TRANSACTION = "55555555-5555-4555-8555-555555555555";

	private static final String INSURER = "66666666-6666-4666-8666-666666666666";

	@Test
	@DisplayName("지급을 시작하면 요청 정보를 고정하고 확인 중 상태로 전환한다")
	void startsPayment() {
		InsurancePayout payout = payout();

		start(payout);

		assertThat(payout.getStatus()).isEqualTo(InsurancePayout.Status.CONFIRMING);
		assertThat(payout.getExternalMemberId()).isEqualTo("42");
		assertThat(payout.getDestinationAccountRef()).isEqualTo(ACCOUNT);
		assertThat(payout.getGrantRef()).isEqualTo(GRANT);
		assertThat(payout.getRequestedAt()).isEqualTo(NOW);
		assertThat(payout.getLeaseToken()).isEqualTo(LEASE);
		assertThat(payout.getLeaseUntil()).isEqualTo(NOW.plusSeconds(30));
	}

	@Test
	@DisplayName("잘못된 선점 시각은 상태와 요청 정보를 변경하지 않는다")
	void rejectsInvalidLeaseWithoutMutation() {
		InsurancePayout payout = payout();

		assertThatThrownBy(() -> payout.startPayment("42", ACCOUNT, GRANT, LEASE, NOW, NOW)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(payout.getStatus()).isEqualTo(InsurancePayout.Status.READY);
		assertThat(payout.getExternalMemberId()).isNull();
		assertThat(payout.getRequestedAt()).isNull();
		assertThat(payout.getLeaseToken()).isNull();
	}

	@Test
	@DisplayName("확인 중인 지급은 새 계좌와 동의로 덮어쓸 수 없다")
	void cannotReplaceRequest() {
		InsurancePayout payout = payout();
		start(payout);

		assertThatThrownBy(() -> payout.startPayment("43", INSURER, TRANSACTION, NEXT_LEASE, NOW.plusSeconds(60),
			NOW.plusSeconds(1))).isInstanceOf(IllegalStateException.class);

		assertThat(payout.getExternalMemberId()).isEqualTo("42");
		assertThat(payout.getDestinationAccountRef()).isEqualTo(ACCOUNT);
		assertThat(payout.getGrantRef()).isEqualTo(GRANT);
		assertThat(payout.getRequestedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("응답 불명 시 요청 정보를 유지하고 재확인을 예약한다")
	void defersWithoutReplacingSnapshot() {
		InsurancePayout payout = payout();
		start(payout);

		payout.deferConfirmation(LEASE, "WONBANK_TIMEOUT", NOW.plusSeconds(60), NOW.plusSeconds(1));

		assertThat(payout.getStatus()).isEqualTo(InsurancePayout.Status.CONFIRMING);
		assertThat(payout.getGrantRef()).isEqualTo(GRANT);
		assertThat(payout.getDestinationAccountRef()).isEqualTo(ACCOUNT);
		assertThat(payout.getRequestedAt()).isEqualTo(NOW);
		assertThat(payout.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(60));
		assertThat(payout.getLastErrorCode()).isEqualTo("WONBANK_TIMEOUT");
		assertThat(payout.getLeaseToken()).isNull();
		assertThat(payout.getLeaseUntil()).isNull();

		assertThatThrownBy(
			() -> payout.claimForRecovery(NEXT_LEASE, NOW.plusSeconds(90), NOW.plusSeconds(59))).isInstanceOf(
			IllegalStateException.class);

		payout.claimForRecovery(NEXT_LEASE, NOW.plusSeconds(90), NOW.plusSeconds(60));

		assertThat(payout.getLeaseToken()).isEqualTo(NEXT_LEASE);
		assertThat(payout.getNextAttemptAt()).isNull();
		assertThat(payout.getGrantRef()).isEqualTo(GRANT);
		assertThat(payout.getRequestedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("선점 만료 전에는 인계할 수 없고 만료 시각부터 인계할 수 있다")
	void transfersLeaseAtExpiration() {
		InsurancePayout payout = payout();
		start(payout);

		assertThatThrownBy(
			() -> payout.claimForRecovery(NEXT_LEASE, NOW.plusSeconds(60), NOW.plusSeconds(29))).isInstanceOf(
			IllegalStateException.class);

		payout.claimForRecovery(NEXT_LEASE, NOW.plusSeconds(60), NOW.plusSeconds(30));

		assertThat(payout.getLeaseToken()).isEqualTo(NEXT_LEASE);
		assertThat(payout.getRequestedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("선점 인계 후 이전 작업자는 완료 결과를 반영할 수 없다")
	void rejectsPreviousWorker() {
		InsurancePayout payout = payout();
		start(payout);

		payout.claimForRecovery(NEXT_LEASE, NOW.plusSeconds(60), NOW.plusSeconds(30));

		assertThatThrownBy(() -> payout.completePayment(LEASE, response(10_000L), NOW.plusSeconds(31))).isInstanceOf(
			IllegalStateException.class);

		assertThat(payout.getStatus()).isEqualTo(InsurancePayout.Status.CONFIRMING);
		assertThat(payout.getTransactionRef()).isNull();

		payout.completePayment(NEXT_LEASE, response(10_000L), NOW.plusSeconds(31));

		assertThat(payout.getStatus()).isEqualTo(InsurancePayout.Status.PAID);
	}

	@Test
	@DisplayName("선점이 만료된 작업자는 완료와 재예약을 할 수 없다")
	void rejectsExpiredWorker() {
		InsurancePayout payout = payout();
		start(payout);

		assertThatThrownBy(() -> payout.completePayment(LEASE, response(10_000L), NOW.plusSeconds(30))).isInstanceOf(
			IllegalStateException.class);

		assertThatThrownBy(() -> payout.deferConfirmation(LEASE, "WONBANK_TIMEOUT", NOW.plusSeconds(60),
			NOW.plusSeconds(30))).isInstanceOf(IllegalStateException.class);

		assertThat(payout.getTransactionRef()).isNull();
		assertThat(payout.getNextAttemptAt()).isNull();
	}

	@Test
	@DisplayName("요청과 다른 금액의 성공 응답은 저장하지 않는다")
	void rejectsMismatchedAmount() {
		InsurancePayout payout = payout();
		start(payout);

		assertThatThrownBy(() -> payout.completePayment(LEASE, response(20_000L), NOW.plusSeconds(2))).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(payout.getStatus()).isEqualTo(InsurancePayout.Status.CONFIRMING);
		assertThat(payout.getTransactionRef()).isNull();
		assertThat(payout.getPaidAt()).isNull();
	}

	@Test
	@DisplayName("성공 결과를 저장하고 동일 결과의 재반영은 기존 값을 유지한다")
	void completesIdempotently() {
		InsurancePayout payout = payout();
		start(payout);

		WonbankClaimPayoutResponse response = response(10_000L);

		payout.completePayment(LEASE, response, NOW.plusSeconds(2));
		payout.completePayment(LEASE, response, NOW.plusMinutes(1));

		assertThat(payout.getStatus()).isEqualTo(InsurancePayout.Status.PAID);
		assertThat(payout.getTransactionRef()).isEqualTo(TRANSACTION);
		assertThat(payout.getInsurerAccountRef()).isEqualTo(INSURER);
		assertThat(payout.getPaidAt()).isEqualTo(NOW.plusSeconds(1));
		assertThat(payout.getLeaseToken()).isNull();
		assertThat(payout.getLeaseUntil()).isNull();
		assertThat(payout.getNextAttemptAt()).isNull();

		WonbankClaimPayoutResponse conflicting = new WonbankClaimPayoutResponse(100L, NEXT_LEASE, INSURER, ACCOUNT,
			10_000L, "KRW", NOW.plusSeconds(1).atOffset(ZoneOffset.UTC));

		assertThatThrownBy(() -> payout.completePayment(LEASE, conflicting, NOW.plusMinutes(1))).isInstanceOf(
			IllegalStateException.class);

		assertThat(payout.getTransactionRef()).isEqualTo(TRANSACTION);
	}

	private InsurancePayout payout() {
		InsurancePayout payout = InsurancePayout.create(10L, 20L, 10_000L);

		// DB가 생성할 지급 ID만 단위 테스트에서 지정한다.
		ReflectionTestUtils.setField(payout, "id", 100L);

		return payout;
	}

	private void start(InsurancePayout payout) {
		payout.startPayment("42", ACCOUNT, GRANT, LEASE, NOW.plusSeconds(30), NOW);
	}

	private WonbankClaimPayoutResponse response(long amount) {
		return new WonbankClaimPayoutResponse(100L, TRANSACTION, INSURER, ACCOUNT, amount, "KRW",
			NOW.plusSeconds(1).atOffset(ZoneOffset.UTC));
	}
}