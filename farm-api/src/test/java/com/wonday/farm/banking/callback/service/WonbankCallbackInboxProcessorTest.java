package com.wonday.farm.banking.callback.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox.Status;
import com.wonday.farm.banking.callback.repository.WonbankCallbackInboxRepository;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.salary.payment.service.SalaryPaymentResultStore;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("원뱅킹 콜백 수신함 처리기 단위 테스트")
class WonbankCallbackInboxProcessorTest {

	private static final long INBOX_ID = 1L;

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private final WonbankCallbackInboxRepository inboxes = mock(WonbankCallbackInboxRepository.class);

	private final SalaryPaymentResultStore salaries = mock(SalaryPaymentResultStore.class);

	private final EntityManager entityManager = mock(EntityManager.class);

	private final WonbankCallbackJson json = new WonbankCallbackJson(new ObjectMapper());

	private final WonbankCallbackInboxProcessor processor = new WonbankCallbackInboxProcessor(inboxes, json, salaries,
		entityManager, Clock.fixed(NOW, ZoneOffset.UTC));

	private WonbankCallbackInbox stored;
	private WonbankTransactionSucceededEvent event;

	@BeforeEach
	void setUp() {
		setEvent("SALARY");
	}

	@Test
	@DisplayName("급여 성공 이벤트를 지급 결과로 반영하고 수신함을 완료한다")
	void processesSalaryEvent() {
		assertThat(processor.process(INBOX_ID)).isTrue();

		ArgumentCaptor<WonbankSalaryPaymentResult> captor = ArgumentCaptor.forClass(WonbankSalaryPaymentResult.class);

		verify(salaries).completeFromCallback(eq(31L), captor.capture());

		WonbankSalaryPaymentResult result = captor.getValue();

		assertThat(result.workAssignmentId()).isEqualTo(31L);
		assertThat(result.transactionRef()).isEqualTo(event.transactionRef());
		assertThat(result.employerAccountRef()).isEqualTo(event.sourceAccountRef());
		assertThat(result.workerAccountRef()).isEqualTo(event.destinationAccountRef());
		assertThat(result.amount()).isEqualTo(120_000L);
		assertThat(result.currency()).isEqualTo("KRW");
		assertThat(result.completedAt()).isEqualTo(event.completedAt());

		assertThat(stored.getStatus()).isEqualTo(Status.PROCESSED);
		assertThat(stored.getProcessedAt()).isEqualTo(NOW_UTC);

		verify(entityManager).refresh(stored, LockModeType.PESSIMISTIC_WRITE);
		verify(inboxes).flush();
	}

	@Test
	@DisplayName("이미 처리한 수신함은 급여 결과를 다시 반영하지 않는다")
	void skipsProcessedInbox() {
		stored.markProcessed(NOW_UTC.minusSeconds(5));

		LocalDateTime originalProcessedAt = stored.getProcessedAt();

		assertThat(processor.process(INBOX_ID)).isTrue();

		assertThat(stored.getProcessedAt()).isEqualTo(originalProcessedAt);
		verifyNoInteractions(salaries);
		verify(inboxes, never()).flush();
	}

	@Test
	@DisplayName("재처리 예정 시각 전에는 급여를 반영하지 않는다")
	void waitsUntilNextAttempt() {
		stored.defer("CALLBACK_TEMPORARY_FAILURE", NOW_UTC.plusSeconds(30), NOW_UTC);

		assertThat(processor.process(INBOX_ID)).isFalse();

		assertThat(stored.getStatus()).isEqualTo(Status.PENDING);
		verifyNoInteractions(salaries);
		verify(inboxes, never()).flush();
	}

	@Test
	@DisplayName("1원 입금 이벤트는 수신함만 완료하고 급여 처리를 호출하지 않는다")
	void processesOneWonWithoutSalaryChange() {
		setEvent("ONE_WON_VERIFICATION");

		assertThat(processor.process(INBOX_ID)).isTrue();

		assertThat(stored.getStatus()).isEqualTo(Status.PROCESSED);
		verifyNoInteractions(salaries);
		verify(inboxes).flush();
	}

	@Test
	@DisplayName("저장된 지문과 본문이 다르면 급여 반영 전에 거절한다")
	void rejectsStoredFingerprintMismatch() {
		ReflectionTestUtils.setField(stored, "payloadSha256", "0".repeat(64));

		assertThatThrownBy(() -> processor.process(INBOX_ID)).isInstanceOf(IllegalStateException.class);

		assertThat(stored.getStatus()).isEqualTo(Status.PENDING);
		verifyNoInteractions(salaries);
		verify(inboxes, never()).flush();
	}

	@Test
	@DisplayName("급여 반영이 실패하면 수신함 완료 처리까지 진행하지 않는다")
	void propagatesSalaryFailure() {
		IllegalStateException failure = new IllegalStateException("급여 반영 실패");

		doThrow(failure).when(salaries).completeFromCallback(eq(31L), any());

		assertThatThrownBy(() -> processor.process(INBOX_ID)).isSameAs(failure);

		assertThat(stored.getStatus()).isEqualTo(Status.PENDING);
		assertThat(stored.getProcessedAt()).isNull();
		verify(inboxes, never()).flush();
	}

	private void setEvent(String transactionType) {
		OffsetDateTime time = NOW.minusSeconds(20).atOffset(ZoneOffset.UTC);

		boolean salary = "SALARY".equals(transactionType);

		event = new WonbankTransactionSucceededEvent(1, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", "TRANSACTION_SUCCEEDED",
			time, "FARM", "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", transactionType,
			salary ? "salary:31" : "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee", "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
			"dddddddd-dddd-4ddd-8ddd-dddddddddddd", salary ? 120_000L : 1L, "KRW", "SUCCEEDED", time);

		stored = WonbankCallbackInbox.received(event.eventRef(), event.transactionRef(), event.transactionType(),
			event.businessReference(), json.encode(event), json.fingerprint(event), NOW_UTC.minusSeconds(10));

		when(inboxes.findByIdForUpdate(INBOX_ID)).thenReturn(Optional.of(stored));
	}
}