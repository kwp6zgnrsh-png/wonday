package com.wonday.farm.salary.payment.service;

import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.wonday.farm.salary.payment.entity.SalaryPayment;
import com.wonday.farm.salary.payment.repository.SalaryPaymentRepository;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.exception.WorkCompletionException;
import com.wonday.farm.work.repository.WorkAssignmentRepository;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@DisplayName("근무 완료 급여 생성 서비스 단위 테스트")
class SalaryPaymentCreationServiceTest {

	private static final long ASSIGNMENT_ID = 31L;
	private static final long EMPLOYER_ID = 10L;
	private static final long WORKER_ID = 5L;

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime COMPLETED_AT = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private final WorkAssignmentRepository assignments = mock(WorkAssignmentRepository.class);

	private final SalaryPaymentRepository payments = mock(SalaryPaymentRepository.class);

	private final EntityManager entityManager = mock(EntityManager.class);

	private final SalaryPaymentCreationService service = new SalaryPaymentCreationService(assignments, payments,
		entityManager, Clock.fixed(NOW, ZoneOffset.UTC));

	private WorkAssignment stored;

	@BeforeEach
	void setUp() {
		stored = assignment(ASSIGNMENT_ID);
		stored.complete(COMPLETED_AT, EMPLOYER_ID);

		given(assignments.findByIdForUpdate(ASSIGNMENT_ID)).willReturn(Optional.of(stored));

		given(assignments.findOwnership(ASSIGNMENT_ID)).willReturn(Optional.of(ownership()));

		given(payments.findByWorkAssignmentIdForUpdate(ASSIGNMENT_ID)).willReturn(Optional.empty());

		given(payments.saveAndFlush(any(SalaryPayment.class))).willAnswer(
			invocation -> invocation.getArgument(0, SalaryPayment.class));
	}

	@Test
	@DisplayName("확정 약정 일당과 근무 완료 근거를 READY 지급 건에 저장한다")
	void createsReadyPaymentFromAgreedWage() {
		SalaryPayment payment = service.createForCompletedAssignment(ASSIGNMENT_ID);

		assertThat(payment.getWorkAssignmentId()).isEqualTo(ASSIGNMENT_ID);
		assertThat(payment.getEmployerId()).isEqualTo(EMPLOYER_ID);
		assertThat(payment.getWorkerId()).isEqualTo(WORKER_ID);
		assertThat(payment.getAmount()).isEqualTo(stored.getAgreedDailyWage());
		assertThat(payment.getCurrency()).isEqualTo("KRW");
		assertThat(payment.getStatus()).isEqualTo(SalaryPayment.Status.READY);
		assertThat(payment.getWorkCompletedAtUtc()).isEqualTo(COMPLETED_AT);
		assertThat(payment.getPaymentAttemptNumber()).isEqualTo(1L);

		assertThat(payment.getRequestedAt()).isNull();
		assertThat(payment.getTransactionRef()).isNull();
		assertThat(payment.getEmployerGrantRef()).isNull();
		assertThat(payment.getWorkerGrantRef()).isNull();

		verify(payments).saveAndFlush(payment);
	}

	@Test
	@DisplayName("같은 근무의 동일한 지급 건이 있으면 새로 저장하지 않는다")
	void reusesExistingPayment() {
		SalaryPayment existing = SalaryPayment.ready(ASSIGNMENT_ID, EMPLOYER_ID, WORKER_ID, stored.getAgreedDailyWage(),
			COMPLETED_AT, COMPLETED_AT);

		given(payments.findByWorkAssignmentIdForUpdate(ASSIGNMENT_ID)).willReturn(Optional.of(existing));

		SalaryPayment result = service.createForCompletedAssignment(ASSIGNMENT_ID);

		assertThat(result).isSameAs(existing);
		verify(entityManager).refresh(existing);
		verify(payments, never()).saveAndFlush(any(SalaryPayment.class));
	}

	@Test
	@DisplayName("기존 지급 건의 금액이 확정 약정과 다르면 변경하지 않고 거절한다")
	void rejectsDifferentSource() {
		SalaryPayment existing = SalaryPayment.ready(ASSIGNMENT_ID, EMPLOYER_ID, WORKER_ID,
			stored.getAgreedDailyWage() + 1L, COMPLETED_AT, COMPLETED_AT);

		given(payments.findByWorkAssignmentIdForUpdate(ASSIGNMENT_ID)).willReturn(Optional.of(existing));

		assertThatThrownBy(() -> service.createForCompletedAssignment(ASSIGNMENT_ID)).isInstanceOf(
			WorkCompletionException.class);

		verify(payments, never()).saveAndFlush(any(SalaryPayment.class));
	}

	@Test
	@DisplayName("완료되지 않은 근무에는 급여 지급 건을 생성하지 않는다")
	void rejectsIncompleteAssignment() {
		given(assignments.findByIdForUpdate(ASSIGNMENT_ID)).willReturn(Optional.of(assignment(ASSIGNMENT_ID)));

		assertThatThrownBy(() -> service.createForCompletedAssignment(ASSIGNMENT_ID)).isInstanceOf(
			WorkCompletionException.class);

		verify(payments, never()).saveAndFlush(any(SalaryPayment.class));
	}

	@Test
	@DisplayName("급여 저장 실패를 호출자에게 전달한다")
	void propagatesSaveFailure() {
		IllegalStateException failure = new IllegalStateException("급여 저장 실패");

		given(payments.saveAndFlush(any(SalaryPayment.class))).willThrow(failure);

		assertThatThrownBy(() -> service.createForCompletedAssignment(ASSIGNMENT_ID)).isSameAs(failure);
	}

	private static WorkAssignmentRepository.Ownership ownership() {
		return new WorkAssignmentRepository.Ownership() {
			@Override
			public long getWorkerId() {
				return WORKER_ID;
			}

			@Override
			public long getEmployerId() {
				return EMPLOYER_ID;
			}
		};
	}
}