package com.wonday.wonbankapi.premium.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("보험료 출금 시도 제어 단위 테스트")
class PremiumPaymentControlTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String MEMBER_ID = "7";

	private static final long AMOUNT = 11_600L;

	private static final String OLD_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String NEW_GRANT = "44444444-4444-4444-8444-444444444444";

	@Test
	@DisplayName("최초 생성 시 허용 시도는 1번이며 동의는 아직 연결하지 않는다")
	void createsInitialControl() {
		PremiumPaymentControl control = control();

		assertThat(control.getContractId()).isEqualTo(42L);
		assertThat(control.getInstallmentNumber()).isEqualTo(1L);
		assertThat(control.getExternalMemberId()).isEqualTo(MEMBER_ID);
		assertThat(control.getAmount()).isEqualTo(AMOUNT);
		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isNull();
		assertThat(control.getCreatedAt()).isEqualTo(NOW);
		assertThat(control.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("현재 허용된 출금 시도에 동의를 연결한다")
	void bindsCurrentAttempt() {
		PremiumPaymentControl control = control();

		bind(control, 1L, OLD_GRANT, NOW.plusSeconds(1));

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(OLD_GRANT);
		assertThat(control.getUpdatedAt()).isEqualTo(NOW.plusSeconds(1));
	}

	@Test
	@DisplayName("같은 시도와 같은 동의의 반복 연결은 변경 시각을 유지한다")
	void repeatedBindingDoesNotChangeState() {
		PremiumPaymentControl control = control();

		bind(control, 1L, OLD_GRANT, NOW.plusSeconds(1));
		bind(control, 1L, OLD_GRANT, NOW.plusSeconds(2));

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(OLD_GRANT);
		assertThat(control.getUpdatedAt()).isEqualTo(NOW.plusSeconds(1));
	}

	@Test
	@DisplayName("같은 출금 시도에서 동의를 변경할 수 없다")
	void rejectsDifferentGrantWithinSameAttempt() {
		PremiumPaymentControl control = control();

		bind(control, 1L, OLD_GRANT, NOW);

		assertThatThrownBy(() -> bind(control, 1L, NEW_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalStateException.class);

		assertThat(control.getGrantRef()).isEqualTo(OLD_GRANT);
		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("현재 시도를 차단하면 다음 시도를 허용하고 동의 연결을 비운다")
	void advancesAfterBlockingCurrentAttempt() {
		PremiumPaymentControl control = control();

		bind(control, 1L, OLD_GRANT, NOW);

		long nextAttempt = block(control, 1L, OLD_GRANT, NOW.plusSeconds(1));

		assertThat(nextAttempt).isEqualTo(2L);
		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isNull();
		assertThat(control.getUpdatedAt()).isEqualTo(NOW.plusSeconds(1));
	}

	@Test
	@DisplayName("이전 시도를 차단한 뒤 새 시도에 새 동의를 연결할 수 있다")
	void bindsNewGrantToNextAttempt() {
		PremiumPaymentControl control = control();

		bind(control, 1L, OLD_GRANT, NOW);
		block(control, 1L, OLD_GRANT, NOW.plusSeconds(1));
		bind(control, 2L, NEW_GRANT, NOW.plusSeconds(2));

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isEqualTo(NEW_GRANT);
	}

	@Test
	@DisplayName("차단된 이전 시도의 늦은 요청은 새 동의를 덮어쓸 수 없다")
	void rejectsLateRequestFromBlockedAttempt() {
		PremiumPaymentControl control = control();

		bind(control, 1L, OLD_GRANT, NOW);
		block(control, 1L, OLD_GRANT, NOW.plusSeconds(1));
		bind(control, 2L, NEW_GRANT, NOW.plusSeconds(2));

		assertThatThrownBy(() -> bind(control, 1L, OLD_GRANT, NOW.plusSeconds(3))).isInstanceOf(
			IllegalStateException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isEqualTo(NEW_GRANT);
		assertThat(control.getUpdatedAt()).isEqualTo(NOW.plusSeconds(2));
	}

	@Test
	@DisplayName("이전 시도 정리 요청을 반복해도 현재 시도와 동의를 변경하지 않는다")
	void repeatedBlockingPreservesNewAttempt() {
		PremiumPaymentControl control = control();

		bind(control, 1L, OLD_GRANT, NOW);
		block(control, 1L, OLD_GRANT, NOW.plusSeconds(1));
		bind(control, 2L, NEW_GRANT, NOW.plusSeconds(2));

		long currentAttempt = block(control, 1L, OLD_GRANT, NOW.plusSeconds(3));

		assertThat(currentAttempt).isEqualTo(2L);
		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isEqualTo(NEW_GRANT);
		assertThat(control.getUpdatedAt()).isEqualTo(NOW.plusSeconds(2));
	}

	@Test
	@DisplayName("아직 도착하지 않은 최초 시도도 차단하여 늦은 실행을 막을 수 있다")
	void blocksAttemptBeforeItsFirstRequestArrives() {
		PremiumPaymentControl control = control();

		block(control, 1L, OLD_GRANT, NOW.plusSeconds(1));

		assertThatThrownBy(() -> bind(control, 1L, OLD_GRANT, NOW.plusSeconds(2))).isInstanceOf(
			IllegalStateException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isNull();
	}

	@Test
	@DisplayName("허용하지 않은 미래 시도 번호로 출금을 시작할 수 없다")
	void rejectsFutureAttemptBinding() {
		PremiumPaymentControl control = control();

		assertThatThrownBy(() -> bind(control, 2L, NEW_GRANT, NOW)).isInstanceOf(IllegalStateException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isNull();
	}

	@Test
	@DisplayName("아직 허용하지 않은 미래 시도를 차단할 수 없다")
	void rejectsBlockingFutureAttempt() {
		PremiumPaymentControl control = control();

		assertThatThrownBy(() -> block(control, 2L, NEW_GRANT, NOW)).isInstanceOf(IllegalStateException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isNull();
	}

	@Test
	@DisplayName("현재 시도의 동의와 다른 값으로 차단할 수 없다")
	void rejectsBlockingWithDifferentGrant() {
		PremiumPaymentControl control = control();

		bind(control, 1L, OLD_GRANT, NOW);

		assertThatThrownBy(() -> block(control, 1L, NEW_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalStateException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(OLD_GRANT);
		assertThat(control.getUpdatedAt()).isEqualTo(NOW);
	}

	@ParameterizedTest
	@CsvSource({"8, 11600", "7, 11601"})
	@DisplayName("기존 요청과 회원 또는 금액이 다르면 연결과 차단을 모두 거절한다")
	void rejectsChangedMemberOrAmount(String memberId, long amount) {
		PremiumPaymentControl control = control();

		assertThatThrownBy(() -> control.bindAttempt(1L, memberId, amount, OLD_GRANT, NOW)).isInstanceOf(
			IllegalArgumentException.class);

		assertThatThrownBy(() -> control.blockAttemptAndAdvance(1L, memberId, amount, OLD_GRANT, NOW)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isNull();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "invalid", "33333333-3333-4333-8333-33333333333"})
	@DisplayName("잘못된 동의 참조값은 연결과 차단을 모두 거절한다")
	void rejectsInvalidGrantRef(String grantRef) {
		PremiumPaymentControl control = control();

		assertThatThrownBy(() -> bind(control, 1L, grantRef, NOW)).isInstanceOf(IllegalArgumentException.class);

		assertThatThrownBy(() -> block(control, 1L, grantRef, NOW)).isInstanceOf(IllegalArgumentException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isNull();
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L})
	@DisplayName("0 이하의 시도 번호로 차단할 수 없다")
	void rejectsNonPositiveAttemptNumber(long attemptNumber) {
		PremiumPaymentControl control = control();

		assertThatThrownBy(() -> block(control, attemptNumber, OLD_GRANT, NOW)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
	}

	@Test
	@DisplayName("처리 시각은 마이크로초로 절삭하고 시계가 뒤로 가도 변경 시각을 유지한다")
	void normalizesTimeAndPreservesMonotonicUpdateTime() {
		PremiumPaymentControl control = control();

		LocalDateTime boundAt = NOW.plusSeconds(1).withNano(123_456_789);

		bind(control, 1L, OLD_GRANT, boundAt);

		assertThat(control.getUpdatedAt()).isEqualTo(boundAt.withNano(123_456_000));

		block(control, 1L, OLD_GRANT, NOW.minusSeconds(1));

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getUpdatedAt()).isEqualTo(boundAt.withNano(123_456_000));
	}

	private PremiumPaymentControl control() {
		return PremiumPaymentControl.create(42L, 1L, MEMBER_ID, AMOUNT, NOW);
	}

	private void bind(PremiumPaymentControl control, long attemptNumber, String grantRef, LocalDateTime now) {
		control.bindAttempt(attemptNumber, MEMBER_ID, AMOUNT, grantRef, now);
	}

	private long block(PremiumPaymentControl control, long attemptNumber, String grantRef, LocalDateTime now) {
		return control.blockAttemptAndAdvance(attemptNumber, MEMBER_ID, AMOUNT, grantRef, now);
	}
}