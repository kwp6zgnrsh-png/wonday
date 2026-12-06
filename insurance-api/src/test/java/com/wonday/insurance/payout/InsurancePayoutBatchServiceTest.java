package com.wonday.insurance.payout;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("보험금 지급 복구 배치 단위 테스트")
class InsurancePayoutBatchServiceTest {

	@Mock
	private InsurancePayoutCandidateReader candidates;

	@Mock
	private InsurancePayoutExecutionService executions;

	@Mock
	private InsurancePayoutStartRetryStore retries;

	private InsurancePayoutBatchService batches;

	@BeforeEach
	void setUp() {
		batches = new InsurancePayoutBatchService(candidates, executions, retries, 20);
	}

	@Test
	@DisplayName("후보가 없으면 지급 실행과 재예약을 호출하지 않는다")
	void skipsEmptyCandidates() {
		when(candidates.findCandidates(20)).thenReturn(List.of());

		batches.process();

		verifyNoInteractions(executions, retries);
	}

	@Test
	@DisplayName("조회된 후보를 순서대로 지급 실행한다")
	void executesCandidates() {
		when(candidates.findCandidates(20)).thenReturn(List.of(10L, 20L));

		batches.process();

		InOrder order = inOrder(executions);

		order.verify(executions).executeApproved(10L);
		order.verify(executions).executeApproved(20L);

		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("첫 지급이 실패해도 재예약 후 다음 지급을 처리한다")
	void continuesAfterExecutionFailure() {
		when(candidates.findCandidates(20)).thenReturn(List.of(10L, 20L));

		when(executions.executeApproved(10L)).thenThrow(new IllegalStateException("지급 준비 실패"));

		batches.process();

		InOrder order = inOrder(executions, retries);

		order.verify(executions).executeApproved(10L);
		order.verify(retries).defer(10L);
		order.verify(executions).executeApproved(20L);
	}

	@Test
	@DisplayName("재예약 저장까지 실패해도 다음 지급을 처리한다")
	void continuesAfterRetryStoreFailure() {
		when(candidates.findCandidates(20)).thenReturn(List.of(10L, 20L));

		when(executions.executeApproved(10L)).thenThrow(new IllegalStateException("지급 준비 실패"));

		doThrow(new IllegalStateException("재예약 저장 실패")).when(retries).defer(10L);

		batches.process();

		verify(executions).executeApproved(20L);
	}

	@Test
	@DisplayName("후보 조회 실패는 호출자에게 전달하고 지급을 시작하지 않는다")
	void propagatesCandidateReadFailure() {
		RuntimeException failure = new IllegalStateException("후보 조회 실패");

		when(candidates.findCandidates(20)).thenThrow(failure);

		assertThatThrownBy(batches::process).isSameAs(failure);

		verifyNoInteractions(executions, retries);
	}

	@Test
	@DisplayName("종료 요청이 있으면 후보 조회를 시작하지 않는다")
	void stopsBeforeReadingWhenInterrupted() {
		try {
			Thread.currentThread().interrupt();

			batches.process();

			verifyNoInteractions(candidates, executions, retries);
		} finally {
			// 다른 테스트에 인터럽트 상태를 남기지 않는다.
			Thread.interrupted();
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1, 1001})
	@DisplayName("허용 범위를 벗어난 배치 크기는 거절한다")
	void rejectsInvalidBatchSize(int batchSize) {
		assertThatThrownBy(
			() -> new InsurancePayoutBatchService(candidates, executions, retries, batchSize)).isInstanceOf(
			IllegalArgumentException.class);
	}
}