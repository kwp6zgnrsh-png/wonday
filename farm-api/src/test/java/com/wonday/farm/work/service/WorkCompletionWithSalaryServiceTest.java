package com.wonday.farm.work.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;

import com.wonday.farm.salary.payment.service.SalaryPaymentExecutionService;
import com.wonday.farm.salary.payment.service.SalaryPaymentExecutionService.Outcome;
import com.wonday.farm.work.dto.WorkCompletionResponse;

/* kwp6zgnrsh */
@DisplayName("근무 완료 후 급여 지급 연결 단위 테스트")
class WorkCompletionWithSalaryServiceTest {

	private static final long EMPLOYER_ID = 10L;
	private static final long ASSIGNMENT_ID = 31L;

	private final WorkCompletionService completions = mock(WorkCompletionService.class);

	private final SalaryPaymentExecutionService payments = mock(SalaryPaymentExecutionService.class);

	private final WorkCompletionResponse completed = new WorkCompletionResponse(ASSIGNMENT_ID,
		OffsetDateTime.parse("2026-12-07T12:00:00+09:00"));

	@Test
	@DisplayName("근무 완료 서비스가 반환한 뒤 급여 지급을 실행한다")
	void executesPaymentAfterCompletionReturns() {
		when(completions.complete(EMPLOYER_ID, ASSIGNMENT_ID)).thenReturn(completed);

		when(payments.execute(ASSIGNMENT_ID)).thenReturn(Outcome.COMPLETED);

		WorkCompletionResponse response = service(true).complete(EMPLOYER_ID, ASSIGNMENT_ID);

		assertThat(response).isSameAs(completed);

		InOrder order = inOrder(completions, payments);

		order.verify(completions).complete(EMPLOYER_ID, ASSIGNMENT_ID);
		order.verify(payments).execute(ASSIGNMENT_ID);
	}

	@Test
	@DisplayName("근무 완료가 실패하면 지급을 시작하지 않고 오류를 전달한다")
	void doesNotPayWhenCompletionFails() {
		IllegalStateException failure = new IllegalStateException("근무 완료 실패");

		when(completions.complete(EMPLOYER_ID, ASSIGNMENT_ID)).thenThrow(failure);

		assertThatThrownBy(() -> service(true).complete(EMPLOYER_ID, ASSIGNMENT_ID)).isSameAs(failure);

		verifyNoInteractions(payments);
	}

	@Test
	@DisplayName("지급 실행이 실패해도 근무 완료 응답은 유지한다")
	void preservesCompletionResponseWhenPaymentFails() {
		when(completions.complete(EMPLOYER_ID, ASSIGNMENT_ID)).thenReturn(completed);

		when(payments.execute(ASSIGNMENT_ID)).thenThrow(new IllegalStateException("지급 처리 실패"));

		WorkCompletionResponse response = service(true).complete(EMPLOYER_ID, ASSIGNMENT_ID);

		assertThat(response).isSameAs(completed);
	}

	@ParameterizedTest
	@EnumSource(Outcome.class)
	@DisplayName("급여 실행 결과와 관계없이 근무 완료 응답을 반환한다")
	void preservesCompletionResponseForEveryOutcome(Outcome outcome) {
		when(completions.complete(EMPLOYER_ID, ASSIGNMENT_ID)).thenReturn(completed);

		when(payments.execute(ASSIGNMENT_ID)).thenReturn(outcome);

		WorkCompletionResponse response = service(true).complete(EMPLOYER_ID, ASSIGNMENT_ID);

		assertThat(response).isSameAs(completed);
	}

	@Test
	@DisplayName("원뱅킹 연동이 비활성화돼 있으면 근무만 완료한다")
	void skipsPaymentWhenDisabled() {
		when(completions.complete(EMPLOYER_ID, ASSIGNMENT_ID)).thenReturn(completed);

		WorkCompletionResponse response = service(false).complete(EMPLOYER_ID, ASSIGNMENT_ID);

		assertThat(response).isSameAs(completed);
		verifyNoInteractions(payments);
	}

	private WorkCompletionWithSalaryService service(boolean enabled) {
		return new WorkCompletionWithSalaryService(completions, payments, enabled);
	}
}