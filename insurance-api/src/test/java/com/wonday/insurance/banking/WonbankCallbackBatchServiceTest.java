package com.wonday.insurance.banking;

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
@DisplayName("원뱅킹 콜백 처리 배치 단위 테스트")
class WonbankCallbackBatchServiceTest {

	@Mock
	private WonbankCallbackCandidateReader candidates;

	@Mock
	private WonbankCallbackInboxProcessor processor;

	@Mock
	private WonbankCallbackRetryStore retries;

	private WonbankCallbackBatchService batches;

	@BeforeEach
	void setUp() {
		batches = new WonbankCallbackBatchService(candidates, processor, retries, 20);
	}

	@Test
	@DisplayName("처리 후보가 없으면 처리기와 재예약을 호출하지 않는다")
	void skipsEmptyCandidates() {
		when(candidates.findCandidates(20)).thenReturn(List.of());

		batches.process();

		verifyNoInteractions(processor, retries);
	}

	@Test
	@DisplayName("후보를 조회된 순서대로 처리한다")
	void processesCandidatesInOrder() {
		when(candidates.findCandidates(20)).thenReturn(List.of(1L, 2L));

		batches.process();

		InOrder order = inOrder(processor);

		order.verify(processor).process(1L);
		order.verify(processor).process(2L);

		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("처리 실패 시 재예약하고 다음 이벤트를 처리한다")
	void continuesAfterProcessingFailure() {
		when(candidates.findCandidates(20)).thenReturn(List.of(1L, 2L));

		when(processor.process(1L)).thenThrow(new IllegalStateException("결과 반영 실패"));

		batches.process();

		InOrder order = inOrder(processor, retries);

		order.verify(processor).process(1L);
		order.verify(retries).defer(1L);
		order.verify(processor).process(2L);
	}

	@Test
	@DisplayName("재예약 저장 실패도 다음 이벤트 처리를 막지 않는다")
	void continuesAfterRetryFailure() {
		when(candidates.findCandidates(20)).thenReturn(List.of(1L, 2L));

		when(processor.process(1L)).thenThrow(new IllegalStateException("결과 반영 실패"));

		doThrow(new IllegalStateException("재예약 저장 실패")).when(retries).defer(1L);

		batches.process();

		verify(processor).process(2L);
	}

	@Test
	@DisplayName("아직 처리할 시각이 아닌 이벤트는 재예약하지 않는다")
	void doesNotRescheduleSkippedCandidate() {
		when(candidates.findCandidates(20)).thenReturn(List.of(1L));

		when(processor.process(1L)).thenReturn(false);

		batches.process();

		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("후보 조회 실패 시 이벤트 처리를 시작하지 않는다")
	void propagatesCandidateReadFailure() {
		RuntimeException failure = new IllegalStateException("후보 조회 실패");

		when(candidates.findCandidates(20)).thenThrow(failure);

		assertThatThrownBy(batches::process).isSameAs(failure);

		verifyNoInteractions(processor, retries);
	}

	@Test
	@DisplayName("종료 요청이 있으면 후보 조회를 시작하지 않는다")
	void stopsWhenInterrupted() {
		try {
			Thread.currentThread().interrupt();

			batches.process();

			verifyNoInteractions(candidates, processor, retries);
		} finally {
			Thread.interrupted();
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1, 1001})
	@DisplayName("허용 범위를 벗어난 배치 크기는 거절한다")
	void rejectsInvalidBatchSize(int batchSize) {
		assertThatThrownBy(
			() -> new WonbankCallbackBatchService(candidates, processor, retries, batchSize)).isInstanceOf(
			IllegalArgumentException.class);
	}
}