package com.wonday.farm.salary.payment.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/* kwp6zgnrsh */
@DisplayName("급여 지급 복구 배치 단위 테스트")
class SalaryPaymentBackgroundServiceTest {

	private final SalaryPaymentCandidateReader candidates = mock(SalaryPaymentCandidateReader.class);

	private final SalaryPaymentExecutionService executions = mock(SalaryPaymentExecutionService.class);

	private final SalaryPaymentBackgroundService service = new SalaryPaymentBackgroundService(candidates, executions,
		20);

	@Test
	@DisplayName("조회된 후보를 반환 순서대로 실행한다")
	void executesCandidatesInOrder() {
		when(candidates.findCandidates(20)).thenReturn(List.of(31L, 32L, 33L));

		service.runOnce();

		InOrder order = inOrder(candidates, executions);

		order.verify(candidates).findCandidates(20);
		order.verify(executions).execute(31L);
		order.verify(executions).execute(32L);
		order.verify(executions).execute(33L);
	}

	@Test
	@DisplayName("중간 지급 건이 실패해도 다음 후보를 실행한다")
	void continuesAfterOnePaymentFails() {
		when(candidates.findCandidates(20)).thenReturn(List.of(31L, 32L, 33L));

		when(executions.execute(32L)).thenThrow(new IllegalStateException("지급 처리 실패"));

		service.runOnce();

		InOrder order = inOrder(executions);

		order.verify(executions).execute(31L);
		order.verify(executions).execute(32L);
		order.verify(executions).execute(33L);
	}

	@Test
	@DisplayName("후보가 없으면 지급 실행을 호출하지 않는다")
	void skipsEmptyCandidates() {
		when(candidates.findCandidates(20)).thenReturn(List.of());

		service.runOnce();

		verifyNoInteractions(executions);
	}

	@Test
	@DisplayName("후보 조회가 실패하면 지급을 실행하지 않고 오류를 전달한다")
	void propagatesCandidateReadFailure() {
		IllegalStateException failure = new IllegalStateException("후보 조회 실패");

		when(candidates.findCandidates(20)).thenThrow(failure);

		assertThatThrownBy(service::runOnce).isSameAs(failure);

		verifyNoInteractions(executions);
	}

	@Test
	@DisplayName("작업 스레드가 중단되면 후보 지급을 시작하지 않는다")
	void stopsWhenInterrupted() {
		when(candidates.findCandidates(20)).thenReturn(List.of(31L, 32L));

		Thread.currentThread().interrupt();

		try {
			service.runOnce();

			verifyNoInteractions(executions);
		} finally {
			// 다른 테스트에 인터럽트 상태가 전달되지 않도록 정리한다.
			Thread.interrupted();
		}
	}
}