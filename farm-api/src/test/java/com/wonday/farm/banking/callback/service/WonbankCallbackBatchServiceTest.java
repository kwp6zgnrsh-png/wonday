package com.wonday.farm.banking.callback.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/* kwp6zgnrsh */
@DisplayName("원뱅킹 콜백 배치 처리 단위 테스트")
class WonbankCallbackBatchServiceTest {

	private final WonbankCallbackCandidateReader candidates = mock(WonbankCallbackCandidateReader.class);

	private final WonbankCallbackInboxProcessor processor = mock(WonbankCallbackInboxProcessor.class);

	private final WonbankCallbackRetryStore retries = mock(WonbankCallbackRetryStore.class);

	private final WonbankCallbackBatchService batches = new WonbankCallbackBatchService(candidates, processor, retries,
		20);

	@Test
	@DisplayName("후보를 조회 순서대로 처리한다")
	void processesCandidatesInOrder() {
		when(candidates.findCandidates(20)).thenReturn(List.of(1L, 2L, 3L));

		batches.process();

		InOrder order = inOrder(candidates, processor);

		order.verify(candidates).findCandidates(20);
		order.verify(processor).process(1L);
		order.verify(processor).process(2L);
		order.verify(processor).process(3L);

		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("처리가 실패하면 재예약한 뒤 다음 후보를 처리한다")
	void retriesFailureAndContinues() {
		when(candidates.findCandidates(20)).thenReturn(List.of(1L, 2L));

		when(processor.process(1L)).thenThrow(new IllegalStateException("처리 실패"));

		batches.process();

		InOrder order = inOrder(processor, retries);

		order.verify(processor).process(1L);
		order.verify(retries).defer(1L);
		order.verify(processor).process(2L);
	}

	@Test
	@DisplayName("실패한 건의 재예약도 실패해도 다음 후보는 처리한다")
	void continuesWhenRetryStorageAlsoFails() {
		when(candidates.findCandidates(20)).thenReturn(List.of(1L, 2L));

		when(processor.process(1L)).thenThrow(new IllegalStateException("처리 실패"));

		doThrow(new IllegalStateException("재예약 실패")).when(retries).defer(1L);

		batches.process();

		verify(processor).process(2L);
	}

	@Test
	@DisplayName("처리 예정 시각 전이라 건너뛴 이벤트는 실패로 재예약하지 않는다")
	void doesNotRetrySkippedEvent() {
		when(candidates.findCandidates(20)).thenReturn(List.of(1L));

		when(processor.process(1L)).thenReturn(false);

		batches.process();

		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("후보가 없으면 처리기와 재예약 저장을 호출하지 않는다")
	void skipsEmptyCandidates() {
		when(candidates.findCandidates(20)).thenReturn(List.of());

		batches.process();

		verifyNoInteractions(processor);
		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("후보 조회 실패는 호출자에게 전달한다")
	void propagatesCandidateReadFailure() {
		IllegalStateException failure = new IllegalStateException("후보 조회 실패");

		when(candidates.findCandidates(20)).thenThrow(failure);

		assertThatThrownBy(batches::process).isSameAs(failure);

		verifyNoInteractions(processor);
		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("스레드가 중단되면 후보 조회도 시작하지 않는다")
	void skipsWhenInterrupted() {
		Thread.currentThread().interrupt();

		try {
			batches.process();

			verifyNoInteractions(candidates);
			verifyNoInteractions(processor);
			verifyNoInteractions(retries);
		} finally {
			Thread.interrupted();
		}
	}
}