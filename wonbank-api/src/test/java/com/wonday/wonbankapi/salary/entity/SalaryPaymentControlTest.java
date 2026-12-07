package com.wonday.wonbankapi.salary.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/* kwp6zgnrsh */
@DisplayName("급여 지급 시도 제어 엔티티 단위 테스트")
class SalaryPaymentControlTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 3, 0);

	private static final String EMPLOYER_GRANT = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String WORKER_GRANT = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	private static final String NEW_EMPLOYER_GRANT = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";

	private static final String NEW_WORKER_GRANT = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";

	private SalaryPaymentControl control;

	@BeforeEach
	void setUp() {
		control = SalaryPaymentControl.create(789L, "101", "42", 120_000L, NOW);
	}

	@Test
	@DisplayName("최초 시도 번호는 1이고 동의는 아직 고정하지 않는다")
	void createsFirstAttempt() {
		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getEmployerGrantRef()).isNull();
		assertThat(control.getWorkerGrantRef()).isNull();
	}

	@Test
	@DisplayName("같은 시도와 동의의 재전송은 기존 값을 유지한다")
	void preservesRepeatedBinding() {
		bind(1L, EMPLOYER_GRANT, WORKER_GRANT, NOW.plusSeconds(1));

		LocalDateTime originalUpdatedAt = control.getUpdatedAt();

		bind(1L, EMPLOYER_GRANT, WORKER_GRANT, NOW.plusSeconds(10));

		assertThat(control.getEmployerGrantRef()).isEqualTo(EMPLOYER_GRANT);
		assertThat(control.getWorkerGrantRef()).isEqualTo(WORKER_GRANT);
		assertThat(control.getUpdatedAt()).isEqualTo(originalUpdatedAt);
	}

	@ParameterizedTest
	@ValueSource(strings = {"EMPLOYER", "WORKER"})
	@DisplayName("같은 시도 번호에서 어느 한쪽 동의도 교체할 수 없다")
	void rejectsGrantChangeWithinAttempt(String party) {
		bind(1L, EMPLOYER_GRANT, WORKER_GRANT, NOW);

		assertThatThrownBy(() -> bind(1L, "EMPLOYER".equals(party) ? NEW_EMPLOYER_GRANT : EMPLOYER_GRANT,
			"WORKER".equals(party) ? NEW_WORKER_GRANT : WORKER_GRANT, NOW.plusSeconds(1))).isInstanceOf(
			IllegalStateException.class);

		assertThat(control.getEmployerGrantRef()).isEqualTo(EMPLOYER_GRANT);
		assertThat(control.getWorkerGrantRef()).isEqualTo(WORKER_GRANT);
	}

	@Test
	@DisplayName("이전 시도를 차단하면 다음 번호만 새 동의를 사용할 수 있다")
	void blocksOldAttemptAndAllowsNext() {
		bind(1L, EMPLOYER_GRANT, WORKER_GRANT, NOW);

		long next = blockFirstAttempt(NOW.plusSeconds(1));

		assertThat(next).isEqualTo(2L);
		assertThat(control.getEmployerGrantRef()).isNull();
		assertThat(control.getWorkerGrantRef()).isNull();

		assertThatThrownBy(() -> bind(1L, EMPLOYER_GRANT, WORKER_GRANT, NOW.plusSeconds(2))).isInstanceOf(
			IllegalStateException.class);

		bind(2L, NEW_EMPLOYER_GRANT, NEW_WORKER_GRANT, NOW.plusSeconds(3));

		assertThat(control.getEmployerGrantRef()).isEqualTo(NEW_EMPLOYER_GRANT);
		assertThat(control.getWorkerGrantRef()).isEqualTo(NEW_WORKER_GRANT);
	}

	@Test
	@DisplayName("이전 정리 요청을 반복해도 새 시도의 동의와 번호를 유지한다")
	void preservesNewAttemptWhenOldResolutionRepeats() {
		bind(1L, EMPLOYER_GRANT, WORKER_GRANT, NOW);
		blockFirstAttempt(NOW.plusSeconds(1));

		bind(2L, NEW_EMPLOYER_GRANT, NEW_WORKER_GRANT, NOW.plusSeconds(2));

		LocalDateTime originalUpdatedAt = control.getUpdatedAt();

		long next = blockFirstAttempt(NOW.plusSeconds(3));

		assertThat(next).isEqualTo(2L);
		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getEmployerGrantRef()).isEqualTo(NEW_EMPLOYER_GRANT);
		assertThat(control.getWorkerGrantRef()).isEqualTo(NEW_WORKER_GRANT);
		assertThat(control.getUpdatedAt()).isEqualTo(originalUpdatedAt);
	}

	@ParameterizedTest
	@CsvSource({"102, 42, 120000", "101, 43, 120000", "101, 42, 120001"})
	@DisplayName("고용주·근로자·금액이 다르면 시도를 변경할 수 없다")
	void rejectsDifferentPayment(String employerId, String workerId, long amount) {
		assertThatThrownBy(() -> control.bindAttempt(1L, employerId, workerId, amount, EMPLOYER_GRANT, WORKER_GRANT,
			NOW)).isInstanceOf(IllegalArgumentException.class);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getEmployerGrantRef()).isNull();
	}

	private void bind(long attemptNumber, String employerGrant, String workerGrant, LocalDateTime now) {
		control.bindAttempt(attemptNumber, "101", "42", 120_000L, employerGrant, workerGrant, now);
	}

	private long blockFirstAttempt(LocalDateTime now) {
		return control.blockAttemptAndAdvance(1L, "101", "42", 120_000L, EMPLOYER_GRANT, WORKER_GRANT, now);
	}
}