package com.wonday.wonbankapi.payout.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("보험금 지급 시도 제어 단위 테스트")
class ClaimPayoutControlTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 3, 0);

	private static final String FIRST_GRANT = "11111111-1111-4111-8111-111111111111";

	private static final String NEXT_GRANT = "22222222-2222-4222-8222-222222222222";

	@Test
	@DisplayName("최초 지급은 1번 시도에 수령 동의를 고정한다")
	void bindsFirstAttempt() {
		ClaimPayoutControl control = control();

		control.bindAttempt(1L, "42", 28_460L, FIRST_GRANT, NOW);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(FIRST_GRANT);
	}

	@Test
	@DisplayName("동일 시도와 동의의 재전송은 변경 시각을 바꾸지 않는다")
	void preservesRepeatedBinding() {
		ClaimPayoutControl control = control();

		control.bindAttempt(1L, "42", 28_460L, FIRST_GRANT, NOW);

		control.bindAttempt(1L, "42", 28_460L, FIRST_GRANT, NOW.plusSeconds(10));

		assertThat(control.getUpdatedAt()).isEqualTo(NOW);
		assertThat(control.getGrantRef()).isEqualTo(FIRST_GRANT);
	}

	@Test
	@DisplayName("동일 시도에서 수령 동의를 교체할 수 없다")
	void rejectsGrantReplacementWithoutResolution() {
		ClaimPayoutControl control = control();

		control.bindAttempt(1L, "42", 28_460L, FIRST_GRANT, NOW);

		assertThatThrownBy(() -> control.bindAttempt(1L, "42", 28_460L, NEXT_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalStateException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(FIRST_GRANT);
	}

	@Test
	@DisplayName("이전 시도를 차단하면 다음 번호에 새 동의를 연결할 수 있다")
	void advancesAndBindsNewGrant() {
		ClaimPayoutControl control = control();

		control.bindAttempt(1L, "42", 28_460L, FIRST_GRANT, NOW);

		long next = control.blockAttemptAndAdvance(1L, "42", 28_460L, FIRST_GRANT, NOW.plusSeconds(1));

		assertThat(next).isEqualTo(2L);
		assertThat(control.getGrantRef()).isNull();

		assertThatThrownBy(() -> control.bindAttempt(1L, "42", 28_460L, FIRST_GRANT, NOW.plusSeconds(2))).isInstanceOf(
			IllegalStateException.class);

		control.bindAttempt(2L, "42", 28_460L, NEXT_GRANT, NOW.plusSeconds(2));

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isEqualTo(NEXT_GRANT);
	}

	@Test
	@DisplayName("이전 정리 요청을 반복해도 새 시도와 동의를 변경하지 않는다")
	void preservesNextAttemptOnRepeatedResolution() {
		ClaimPayoutControl control = control();

		control.bindAttempt(1L, "42", 28_460L, FIRST_GRANT, NOW);

		control.blockAttemptAndAdvance(1L, "42", 28_460L, FIRST_GRANT, NOW.plusSeconds(1));

		control.bindAttempt(2L, "42", 28_460L, NEXT_GRANT, NOW.plusSeconds(2));

		LocalDateTime updatedAt = control.getUpdatedAt();

		long next = control.blockAttemptAndAdvance(1L, "42", 28_460L, FIRST_GRANT, NOW.plusSeconds(3));

		assertThat(next).isEqualTo(2L);
		assertThat(control.getGrantRef()).isEqualTo(NEXT_GRANT);
		assertThat(control.getUpdatedAt()).isEqualTo(updatedAt);
	}

	@Test
	@DisplayName("회원이나 지급액이 다르면 기존 시도를 변경할 수 없다")
	void rejectsDifferentOwnerOrAmount() {
		ClaimPayoutControl control = control();

		control.bindAttempt(1L, "42", 28_460L, FIRST_GRANT, NOW);

		assertThatThrownBy(
			() -> control.blockAttemptAndAdvance(1L, "43", 28_460L, FIRST_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalArgumentException.class);

		assertThatThrownBy(
			() -> control.blockAttemptAndAdvance(1L, "42", 28_461L, FIRST_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(FIRST_GRANT);
	}

	@Test
	@DisplayName("허용하지 않은 미래 시도를 정리할 수 없다")
	void rejectsFutureAttempt() {
		ClaimPayoutControl control = control();

		assertThatThrownBy(() -> control.blockAttemptAndAdvance(2L, "42", 28_460L, FIRST_GRANT, NOW)).isInstanceOf(
			IllegalStateException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isNull();
	}

	@Test
	@DisplayName("시도 번호가 최댓값이면 상태 변경 없이 거절한다")
	void rejectsAttemptOverflow() {
		ClaimPayoutControl control = control();

		ReflectionTestUtils.setField(control, "attemptNumber", Long.MAX_VALUE);

		assertThatThrownBy(
			() -> control.blockAttemptAndAdvance(Long.MAX_VALUE, "42", 28_460L, FIRST_GRANT, NOW)).isInstanceOf(
			ArithmeticException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(Long.MAX_VALUE);
		assertThat(control.getGrantRef()).isNull();
	}

	private ClaimPayoutControl control() {
		return ClaimPayoutControl.create(100L, "42", 28_460L, NOW);
	}
}