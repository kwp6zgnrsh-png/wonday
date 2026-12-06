package com.wonday.insurance.premium;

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
import org.springframework.dao.DataAccessResourceFailureException;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 배치 실행 서비스 단위 테스트")
class PremiumPaymentBatchServiceTest {

	private static final int BATCH_SIZE = 20;

	private static final PremiumPaymentCandidate FIRST = new PremiumPaymentCandidate(7L, 42L, 1);

	private static final PremiumPaymentCandidate SECOND = new PremiumPaymentCandidate(8L, 43L, 1);

	@Mock
	private PremiumPaymentCandidateReader candidates;

	@Mock
	private PremiumPaymentCandidateProcessor processor;

	private PremiumPaymentBatchService service;

	@BeforeEach
	void setUp() {
		service = new PremiumPaymentBatchService(candidates, processor, BATCH_SIZE);
	}

	@Test
	@DisplayName("자동출금 후보를 설정된 개수로 조회하고 조회 순서대로 실행한다")
	void processesAutomaticPaymentsInOrder() {
		when(candidates.findAutomaticPayments(BATCH_SIZE)).thenReturn(List.of(FIRST, SECOND));

		service.processAutomaticPayments();

		InOrder order = inOrder(candidates, processor);

		order.verify(candidates).findAutomaticPayments(BATCH_SIZE);
		order.verify(processor).payAutomatically(FIRST);
		order.verify(processor).payAutomatically(SECOND);

		verifyNoMoreInteractions(candidates, processor);
	}

	@Test
	@DisplayName("결과 확인 후보를 별도로 조회하고 조회 순서대로 실행한다")
	void processesConfirmationsInOrder() {
		when(candidates.findConfirmations(BATCH_SIZE)).thenReturn(List.of(FIRST, SECOND));

		service.processConfirmations();

		InOrder order = inOrder(candidates, processor);

		order.verify(candidates).findConfirmations(BATCH_SIZE);
		order.verify(processor).confirm(FIRST);
		order.verify(processor).confirm(SECOND);

		verifyNoMoreInteractions(candidates, processor);
	}

	@Test
	@DisplayName("첫 자동출금 후보가 실패해도 다음 후보를 실행한다")
	void continuesAfterAutomaticPaymentFailure() {
		when(candidates.findAutomaticPayments(BATCH_SIZE)).thenReturn(List.of(FIRST, SECOND));

		doThrow(new IllegalStateException("합성 자동출금 실패")).when(processor).payAutomatically(FIRST);

		service.processAutomaticPayments();

		InOrder order = inOrder(processor);

		order.verify(processor).payAutomatically(FIRST);
		order.verify(processor).payAutomatically(SECOND);

		verifyNoMoreInteractions(processor);
	}

	@Test
	@DisplayName("첫 결과 확인 후보가 실패해도 다음 후보를 실행한다")
	void continuesAfterConfirmationFailure() {
		when(candidates.findConfirmations(BATCH_SIZE)).thenReturn(List.of(FIRST, SECOND));

		doThrow(new IllegalStateException("합성 결과 확인 실패")).when(processor).confirm(FIRST);

		service.processConfirmations();

		InOrder order = inOrder(processor);

		order.verify(processor).confirm(FIRST);
		order.verify(processor).confirm(SECOND);

		verifyNoMoreInteractions(processor);
	}

	@Test
	@DisplayName("자동출금 후보가 없으면 실행기를 호출하지 않는다")
	void skipsEmptyAutomaticPaymentCandidates() {
		when(candidates.findAutomaticPayments(BATCH_SIZE)).thenReturn(List.of());

		service.processAutomaticPayments();

		verify(candidates).findAutomaticPayments(BATCH_SIZE);
		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("결과 확인 후보가 없으면 실행기를 호출하지 않는다")
	void skipsEmptyConfirmationCandidates() {
		when(candidates.findConfirmations(BATCH_SIZE)).thenReturn(List.of());

		service.processConfirmations();

		verify(candidates).findConfirmations(BATCH_SIZE);
		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("자동출금 후보 조회의 DB 장애는 호출부로 전달한다")
	void propagatesAutomaticCandidateQueryFailure() {
		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 후보 조회 실패");

		when(candidates.findAutomaticPayments(BATCH_SIZE)).thenThrow(failure);

		assertThatThrownBy(service::processAutomaticPayments).isSameAs(failure);

		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("결과 확인 후보 조회의 DB 장애는 호출부로 전달한다")
	void propagatesConfirmationCandidateQueryFailure() {
		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 확인 후보 조회 실패");

		when(candidates.findConfirmations(BATCH_SIZE)).thenThrow(failure);

		assertThatThrownBy(service::processConfirmations).isSameAs(failure);

		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("이미 종료 요청된 스레드에서는 후보를 조회하지 않는다")
	void skipsQueriesWhenAlreadyInterrupted() {
		try {
			Thread.currentThread().interrupt();

			service.processAutomaticPayments();
			service.processConfirmations();
		} finally {
			// 다른 테스트에 인터럽트 상태를 남기지 않는다.
			Thread.interrupted();
		}

		verifyNoInteractions(candidates, processor);
	}

	@Test
	@DisplayName("자동출금 처리 중 종료 요청이 오면 다음 후보를 실행하지 않는다")
	void stopsAutomaticPaymentsAfterInterruption() {
		when(candidates.findAutomaticPayments(BATCH_SIZE)).thenReturn(List.of(FIRST, SECOND));

		doAnswer(invocation -> {
			Thread.currentThread().interrupt();
			return null;
		}).when(processor).payAutomatically(FIRST);

		try {
			service.processAutomaticPayments();
		} finally {
			Thread.interrupted();
		}

		verify(processor).payAutomatically(FIRST);
		verifyNoMoreInteractions(processor);
	}

	@Test
	@DisplayName("결과 확인 중 종료 요청이 오면 다음 후보를 실행하지 않는다")
	void stopsConfirmationsAfterInterruption() {
		when(candidates.findConfirmations(BATCH_SIZE)).thenReturn(List.of(FIRST, SECOND));

		doAnswer(invocation -> {
			Thread.currentThread().interrupt();
			return null;
		}).when(processor).confirm(FIRST);

		try {
			service.processConfirmations();
		} finally {
			Thread.interrupted();
		}

		verify(processor).confirm(FIRST);
		verifyNoMoreInteractions(processor);
	}

	@Test
	@DisplayName("후보 처리 오류와 종료 요청이 함께 발생해도 다음 후보를 실행하지 않는다")
	void stopsWhenFailureOccursWithInterruption() {
		when(candidates.findAutomaticPayments(BATCH_SIZE)).thenReturn(List.of(FIRST, SECOND));

		doAnswer(invocation -> {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("합성 종료 중 실패");
		}).when(processor).payAutomatically(FIRST);

		try {
			service.processAutomaticPayments();
		} finally {
			Thread.interrupted();
		}

		verify(processor).payAutomatically(FIRST);
		verifyNoMoreInteractions(processor);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1, 1001})
	@DisplayName("허용 범위를 벗어난 배치 크기는 거절한다")
	void rejectsInvalidBatchSize(int batchSize) {
		assertThatThrownBy(() -> new PremiumPaymentBatchService(candidates, processor, batchSize)).isInstanceOf(
			IllegalArgumentException.class);
	}
}