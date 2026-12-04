package com.wonday.wonbankapi.outbox.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.outbox.dto.ClaimedOutboxEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent.Status;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;

@ExtendWith(MockitoExtension.class)
@DisplayName("outbox 이벤트 선점 서비스 단위 테스트")
class OutboxLeaseServiceTest {

	private static final Long EVENT_ID = 400L;
	private static final Long SECOND_EVENT_ID = 401L;

	private static final String EVENT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String BUSINESS_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String LOCK_TOKEN = "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa";

	private static final List<Status> READY_STATUSES = List.of(Status.PENDING, Status.FAILED);

	@Mock
	private OutboxEventRepository events;

	private OutboxLeaseService service;
	private LocalDateTime now;

	@BeforeEach
	void setUp() {
		now = TestFixtures.nowUtc();
		service = newService(TestFixtures.CLOCK);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"PENDING", "FAILED", "PROCESSING"})
	@DisplayName("DB 조건에 맞는 이벤트를 새 작업 토큰으로 선점하고 최신 상태를 반환한다")
	void claimsEligibleEvent(Status previousStatus) {
		OutboxEvent event = event(EVENT_ID);
		ReflectionTestUtils.setField(event, "status", previousStatus);
		ReflectionTestUtils.setField(event, "attemptCount", 3);

		stubCandidates(List.of(EVENT_ID));
		stubSuccessfulClaim(event);

		ClaimedOutboxEvent claimed = service.claimNext().orElseThrow();

		assertThat(claimed.eventId()).isEqualTo(EVENT_ID);
		assertThat(claimed.eventRef()).isEqualTo(EVENT_REF);
		assertThat(claimed.transactionId()).isEqualTo(300L);
		assertThat(claimed.eventType()).isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(claimed.payload()).isEqualTo(event.getPayload());
		assertThat(claimed.attemptCount()).isEqualTo(4);
		assertThat(claimed.occurredAt()).isEqualTo(now);
		assertThat(claimed.lockedUntil()).isEqualTo(now.plusSeconds(60));

		assertThat(UUID.fromString(claimed.lockToken()).toString()).isEqualTo(claimed.lockToken());

		InOrder order = inOrder(events);

		order.verify(events).findClaimableIds(READY_STATUSES, Status.PROCESSING, now, PageRequest.of(0, 20));

		order.verify(events)
			.tryClaim(EVENT_ID, READY_STATUSES, Status.PROCESSING, claimed.lockToken(), now, now.plusSeconds(60));

		order.verify(events).findById(EVENT_ID);
	}

	@Test
	@DisplayName("처리 후보가 없으면 선점 UPDATE 없이 빈 결과를 반환한다")
	void returnsEmptyWithoutCandidates() {
		stubCandidates(List.of());

		assertThat(service.claimNext()).isEmpty();

		verify(events, never()).tryClaim(anyLong(), anyList(), any(), anyString(), any(), any());
		verify(events, never()).findById(anyLong());
	}

	@Test
	@DisplayName("첫 후보를 다른 작업자가 선점했으면 다음 후보를 시도한다")
	void triesNextCandidateAfterClaimConflict() {
		OutboxEvent second = event(SECOND_EVENT_ID);

		stubCandidates(List.of(EVENT_ID, SECOND_EVENT_ID));

		when(events.tryClaim(eq(EVENT_ID), eq(READY_STATUSES), eq(Status.PROCESSING), anyString(), eq(now),
			eq(now.plusSeconds(60)))).thenReturn(0);

		stubSuccessfulClaim(second);

		ClaimedOutboxEvent claimed = service.claimNext().orElseThrow();

		assertThat(claimed.eventId()).isEqualTo(SECOND_EVENT_ID);

		verify(events, never()).findById(EVENT_ID);
		verify(events).findById(SECOND_EVENT_ID);
	}

	@Test
	@DisplayName("모든 후보의 선점에 실패하면 빈 결과를 반환한다")
	void returnsEmptyWhenAllCandidatesWereClaimed() {
		stubCandidates(List.of(EVENT_ID, SECOND_EVENT_ID));

		when(events.tryClaim(anyLong(), eq(READY_STATUSES), eq(Status.PROCESSING), anyString(), eq(now),
			eq(now.plusSeconds(60)))).thenReturn(0);

		assertThat(service.claimNext()).isEmpty();

		verify(events, times(2)).tryClaim(anyLong(), eq(READY_STATUSES), eq(Status.PROCESSING), anyString(), eq(now),
			eq(now.plusSeconds(60)));

		verify(events, never()).findById(anyLong());
	}

	@Test
	@DisplayName("선점 후 이벤트를 다시 읽을 수 없으면 실패를 전파한다")
	void rejectsMissingEventAfterClaim() {
		stubCandidates(List.of(EVENT_ID));

		when(events.tryClaim(eq(EVENT_ID), eq(READY_STATUSES), eq(Status.PROCESSING), anyString(), eq(now),
			eq(now.plusSeconds(60)))).thenReturn(1);

		when(events.findById(EVENT_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(service::claimNext).isInstanceOf(IllegalStateException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"status", "token"})
	@DisplayName("선점 후 조회한 상태나 작업 토큰이 다르면 결과를 반환하지 않는다")
	void rejectsInconsistentClaimState(String invalidCase) {
		OutboxEvent event = event(EVENT_ID);

		stubCandidates(List.of(EVENT_ID));

		when(events.tryClaim(eq(EVENT_ID), eq(READY_STATUSES), eq(Status.PROCESSING), anyString(), eq(now),
			eq(now.plusSeconds(60)))).thenAnswer(invocation -> {
			String token = invocation.getArgument(3);

			ReflectionTestUtils.setField(event, "status",
				invalidCase.equals("status") ? Status.PENDING : Status.PROCESSING);

			ReflectionTestUtils.setField(event, "lockToken", invalidCase.equals("token") ? "different-token" : token);

			return 1;
		});

		when(events.findById(EVENT_ID)).thenReturn(Optional.of(event));

		assertThatThrownBy(service::claimNext).isInstanceOf(IllegalStateException.class);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1})
	@DisplayName("완료 처리는 현재 작업 토큰을 전달하고 DB 반영 여부를 반환한다")
	void marksPublishedWithCurrentToken(int updated) {
		ClaimedOutboxEvent claimed = claimed(1);

		when(events.markPublished(EVENT_ID, Status.PROCESSING, Status.PUBLISHED, LOCK_TOKEN, now)).thenReturn(updated);

		boolean result = service.markPublished(claimed);

		assertThat(result).isEqualTo(updated == 1);

		verify(events).markPublished(EVENT_ID, Status.PROCESSING, Status.PUBLISHED, LOCK_TOKEN, now);
	}

	@ParameterizedTest(name = "시도 {0}회 → {1}초 후 재시도")
	@CsvSource({"1, 5", "2, 10", "3, 20", "4, 40", "5, 80", "6, 160", "7, 300", "8, 300", "100, 300",
		"2147483647, 300"})
	@DisplayName("재시도 간격을 지수적으로 늘리고 최대 300초로 제한한다")
	void appliesRetryBackoff(int attemptCount, long expectedDelaySeconds) {
		ClaimedOutboxEvent claimed = claimed(attemptCount);

		when(events.markRetryable(EVENT_ID, Status.PROCESSING, Status.FAILED, LOCK_TOKEN, now,
			now.plusSeconds(expectedDelaySeconds), "DELIVERY_FAILED")).thenReturn(1);

		assertThat(service.markRetryable(claimed, "DELIVERY_FAILED")).isTrue();

		verify(events).markRetryable(EVENT_ID, Status.PROCESSING, Status.FAILED, LOCK_TOKEN, now,
			now.plusSeconds(expectedDelaySeconds), "DELIVERY_FAILED");
	}

	@Test
	@DisplayName("재시도 상태 UPDATE가 거절되면 false를 반환한다")
	void returnsFalseWhenRetryOwnershipWasLost() {
		ClaimedOutboxEvent claimed = claimed(1);

		when(events.markRetryable(EVENT_ID, Status.PROCESSING, Status.FAILED, LOCK_TOKEN, now, now.plusSeconds(5),
			"DELIVERY_FAILED")).thenReturn(0);

		assertThat(service.markRetryable(claimed, "DELIVERY_FAILED")).isFalse();
	}

	@Test
	@DisplayName("시계가 뒤로 조정돼도 완료와 재시도 시각은 이벤트 발생 이전이 되지 않는다")
	void doesNotRecordResultBeforeEventOccurred() {
		Clock earlierClock = Clock.offset(TestFixtures.CLOCK, Duration.ofSeconds(-10));

		service = newService(earlierClock);

		ClaimedOutboxEvent claimed = claimed(1);

		when(events.markPublished(EVENT_ID, Status.PROCESSING, Status.PUBLISHED, LOCK_TOKEN, now)).thenReturn(1);

		when(events.markRetryable(EVENT_ID, Status.PROCESSING, Status.FAILED, LOCK_TOKEN, now, now.plusSeconds(5),
			"DELIVERY_FAILED")).thenReturn(1);

		assertThat(service.markPublished(claimed)).isTrue();
		assertThat(service.markRetryable(claimed, "DELIVERY_FAILED")).isTrue();
	}

	@ParameterizedTest
	@MethodSource("invalidErrorCodes")
	@DisplayName("잘못된 오류 코드는 DB UPDATE 전에 거절한다")
	void rejectsInvalidErrorCode(String errorCode) {
		assertThatThrownBy(() -> service.markRetryable(claimed(1), errorCode)).isInstanceOf(
			IllegalArgumentException.class);

		verifyNoInteractions(events);
	}

	@Test
	@DisplayName("선점 결과가 없으면 완료와 재시도 처리를 거절한다")
	void rejectsMissingClaim() {
		assertThatThrownBy(() -> service.markPublished(null)).isInstanceOf(NullPointerException.class);

		assertThatThrownBy(() -> service.markRetryable(null, "DELIVERY_FAILED")).isInstanceOf(
			NullPointerException.class);

		verifyNoInteractions(events);
	}

	@ParameterizedTest
	@ValueSource(strings = {"eventId", "token", "attemptCount", "occurredAt", "lockedUntil"})
	@DisplayName("필수 선점 정보가 잘못되면 완료와 재시도 UPDATE를 실행하지 않는다")
	void rejectsInvalidClaim(String invalidCase) {
		ClaimedOutboxEvent invalid = new ClaimedOutboxEvent(invalidCase.equals("eventId") ? 0L : EVENT_ID, EVENT_REF,
			300L, OutboxEvent.TRANSACTION_SUCCEEDED, "{}", invalidCase.equals("token") ? "" : LOCK_TOKEN,
			invalidCase.equals("attemptCount") ? 0 : 1, invalidCase.equals("occurredAt") ? null : now,
			invalidCase.equals("lockedUntil") ? null : now.plusSeconds(60));

		assertThatThrownBy(() -> service.markPublished(invalid)).isInstanceOfAny(IllegalArgumentException.class,
			NullPointerException.class);

		assertThatThrownBy(() -> service.markRetryable(invalid, "DELIVERY_FAILED")).isInstanceOfAny(
			IllegalArgumentException.class, NullPointerException.class);

		verifyNoInteractions(events);
	}

	@Test
	@DisplayName("DB 완료 처리 실패를 숨기지 않고 호출부에 전달한다")
	void propagatesPublishUpdateFailure() {
		IllegalStateException failure = new IllegalStateException("테스트 완료 UPDATE 실패");

		when(events.markPublished(EVENT_ID, Status.PROCESSING, Status.PUBLISHED, LOCK_TOKEN, now)).thenThrow(failure);

		assertThatThrownBy(() -> service.markPublished(claimed(1))).isSameAs(failure);
	}

	@ParameterizedTest
	@CsvSource({"0, 5, 300", "3601, 5, 300", "60, 0, 300", "60, 10, 5", "60, 5, 86401"})
	@DisplayName("처리 기한과 재시도 간격 설정이 잘못되면 구성을 거절한다")
	void rejectsInvalidConfiguration(long leaseSeconds, long retryBaseSeconds, long retryMaxSeconds) {
		assertThatThrownBy(() -> new OutboxLeaseService(events, TestFixtures.CLOCK, leaseSeconds, retryBaseSeconds,
			retryMaxSeconds)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(events);
	}

	private void stubCandidates(List<Long> candidates) {
		when(events.findClaimableIds(READY_STATUSES, Status.PROCESSING, now, PageRequest.of(0, 20))).thenReturn(
			candidates);
	}

	private void stubSuccessfulClaim(OutboxEvent event) {
		when(events.tryClaim(eq(event.getId()), eq(READY_STATUSES), eq(Status.PROCESSING), anyString(), eq(now),
			eq(now.plusSeconds(60)))).thenAnswer(invocation -> {
			String token = invocation.getArgument(3);
			LocalDateTime lockedUntil = invocation.getArgument(5);

			ReflectionTestUtils.setField(event, "status", Status.PROCESSING);
			ReflectionTestUtils.setField(event, "lockToken", token);
			ReflectionTestUtils.setField(event, "lockedUntil", lockedUntil);
			ReflectionTestUtils.setField(event, "attemptCount", event.getAttemptCount() + 1);

			return 1;
		});

		when(events.findById(event.getId())).thenReturn(Optional.of(event));
	}

	private OutboxEvent event(Long eventId) {
		BankTransaction transaction = BankTransaction.requestMockFunding(BUSINESS_REF, 200L, 1_000L, now);

		ReflectionTestUtils.setField(transaction, "id", 300L);
		transaction.succeed(now);

		OutboxEvent event = OutboxEvent.pending(transaction, EVENT_REF, "{\"schemaVersion\":1}");

		ReflectionTestUtils.setField(event, "id", eventId);

		return event;
	}

	private ClaimedOutboxEvent claimed(int attemptCount) {
		return new ClaimedOutboxEvent(EVENT_ID, EVENT_REF, 300L, OutboxEvent.TRANSACTION_SUCCEEDED, "{}", LOCK_TOKEN,
			attemptCount, now, now.plusSeconds(60));
	}

	private OutboxLeaseService newService(Clock clock) {
		return new OutboxLeaseService(events, clock, 60L, 5L, 300L);
	}

	private static Stream<String> invalidErrorCodes() {
		return Stream.of((String)null, "", "delivery_failed", "DELIVERY FAILED", "1DELIVERY_FAILED", "A".repeat(65));
	}
}