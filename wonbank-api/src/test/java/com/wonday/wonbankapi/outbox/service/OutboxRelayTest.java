package com.wonday.wonbankapi.outbox.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("outbox 자동 실행 작업 단위 테스트")
class OutboxRelayTest {

	@Mock
	private OutboxPublisher publisher;

	private OutboxRelay relay;

	@BeforeEach
	void setUp() {
		relay = new OutboxRelay(publisher, 20);
	}

	@AfterEach
	void clearInterrupt() {
		// 인터럽트 검증이 다음 테스트에 영향을 주지 않게 한다.
		Thread.interrupted();
	}

	@Test
	@DisplayName("처리 대상이 없으면 첫 조회 후 즉시 종료한다")
	void stopsWithoutPendingEvents() {
		when(publisher.publishNext()).thenReturn(false);

		relay.relay();

		verify(publisher).publishNext();
		verifyNoMoreInteractions(publisher);
	}

	@Test
	@DisplayName("처리 대상이 계속 있어도 실행당 최대 20건만 처리한다")
	void respectsBatchLimit() {
		when(publisher.publishNext()).thenReturn(true);

		relay.relay();

		verify(publisher, times(20)).publishNext();
		verifyNoMoreInteractions(publisher);
	}

	@Test
	@DisplayName("처리 도중 대상이 없어지면 남은 횟수를 실행하지 않는다")
	void stopsWhenQueueBecomesEmpty() {
		when(publisher.publishNext()).thenReturn(true).thenReturn(true).thenReturn(false);

		relay.relay();

		verify(publisher, times(3)).publishNext();
		verifyNoMoreInteractions(publisher);
	}

	@Test
	@DisplayName("발행 호출이 실패하면 현재 실행을 중단하고 예외를 전파하지 않는다")
	void containsPublisherFailure() {
		when(publisher.publishNext()).thenThrow(new IllegalStateException("테스트 선점 DB 오류"));

		assertThatCode(relay::relay).doesNotThrowAnyException();

		verify(publisher).publishNext();
		verifyNoMoreInteractions(publisher);
	}

	@Test
	@DisplayName("이전 실행이 실패했어도 다음 실행에서 다시 처리할 수 있다")
	void retriesOnNextInvocationAfterFailure() {
		when(publisher.publishNext()).thenThrow(new IllegalStateException("테스트 일시적 DB 오류")).thenReturn(false);

		relay.relay();
		relay.relay();

		verify(publisher, times(2)).publishNext();
	}

	@Test
	@DisplayName("실행 전에 인터럽트 상태이면 발행을 시작하지 않는다")
	void skipsWhenAlreadyInterrupted() {
		Thread.currentThread().interrupt();

		relay.relay();

		verifyNoInteractions(publisher);
		assertThat(Thread.currentThread().isInterrupted()).isTrue();
	}

	@Test
	@DisplayName("처리 중 인터럽트가 설정되면 다음 이벤트를 처리하지 않는다")
	void stopsAfterInterruptDuringProcessing() {
		when(publisher.publishNext()).thenAnswer(invocation -> {
			Thread.currentThread().interrupt();
			return true;
		});

		relay.relay();

		verify(publisher).publishNext();
		verifyNoMoreInteractions(publisher);

		assertThat(Thread.currentThread().isInterrupted()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 100})
	@DisplayName("허용 범위의 최소·최대 처리 개수를 적용한다")
	void supportsBatchSizeBoundaries(int batchSize) {
		OutboxRelay configuredRelay = new OutboxRelay(publisher, batchSize);

		when(publisher.publishNext()).thenReturn(true);

		configuredRelay.relay();

		verify(publisher, times(batchSize)).publishNext();
	}

	@ParameterizedTest
	@ValueSource(ints = {-1, 0, 101})
	@DisplayName("실행당 처리 개수가 1~100 범위를 벗어나면 구성을 거절한다")
	void rejectsInvalidBatchSize(int batchSize) {
		assertThatThrownBy(() -> new OutboxRelay(publisher, batchSize)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(publisher);
	}
}