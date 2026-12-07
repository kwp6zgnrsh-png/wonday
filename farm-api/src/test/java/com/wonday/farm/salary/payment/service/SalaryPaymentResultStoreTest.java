package com.wonday.farm.salary.payment.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResolution;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.salary.payment.entity.SalaryPayment;
import com.wonday.farm.salary.payment.entity.SalaryPayment.Status;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException.Reason;
import com.wonday.farm.salary.payment.repository.SalaryPaymentRepository;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@DisplayName("급여 지급 결과 저장 서비스 단위 테스트")
class SalaryPaymentResultStoreTest {

	private static final long PAYMENT_ID = 100L;
	private static final long ASSIGNMENT_ID = 31L;
	private static final long AMOUNT = 120_000L;

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private static final String EMPLOYER_ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String WORKER_ACCOUNT = "22222222-2222-4222-8222-222222222222";

	private static final String EMPLOYER_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String WORKER_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String TOKEN = "55555555-5555-4555-8555-555555555555";

	private static final String NEW_TOKEN = "66666666-6666-4666-8666-666666666666";

	private static final String TRANSACTION_REF = "77777777-7777-4777-8777-777777777777";

	private static final String OTHER_TRANSACTION_REF = "88888888-8888-4888-8888-888888888888";

	private final SalaryPaymentRepository payments = mock(SalaryPaymentRepository.class);

	private final EntityManager entityManager = mock(EntityManager.class);

	private final Clock clock = mock(Clock.class);

	private final AtomicReference<Instant> currentTime = new AtomicReference<>(NOW);

	private SalaryPaymentResultStore store;
	private SalaryPayment stored;
	private SalaryPaymentPreparation preparation;

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenAnswer(invocation -> currentTime.get());

		store = new SalaryPaymentResultStore(payments, entityManager, clock);

		stored = SalaryPayment.ready(ASSIGNMENT_ID, 10L, 5L, AMOUNT, NOW_UTC.minusMinutes(1), NOW_UTC.minusMinutes(1));

		ReflectionTestUtils.setField(stored, "id", PAYMENT_ID);

		stored.beginRequest(EMPLOYER_ACCOUNT, WORKER_ACCOUNT, EMPLOYER_GRANT, WORKER_GRANT, TOKEN,
			NOW_UTC.minusSeconds(10), NOW_UTC.plusSeconds(50));

		preparation = new SalaryPaymentPreparation(PAYMENT_ID, 1L, TOKEN, false, EMPLOYER_ACCOUNT, WORKER_ACCOUNT,
			new WonbankSalaryPaymentRequest(ASSIGNMENT_ID, "10", "5", EMPLOYER_GRANT, WORKER_GRANT, AMOUNT));

		when(payments.findByIdForUpdate(PAYMENT_ID)).thenReturn(Optional.of(stored));
	}

	@Test
	@DisplayName("현재 선점자의 성공 결과를 PAID로 저장하고 선점을 해제한다")
	void completesPayment() {
		boolean accepted = store.complete(preparation, success());

		assertThat(accepted).isTrue();
		assertThat(stored.getStatus()).isEqualTo(Status.PAID);
		assertThat(stored.getTransactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(stored.getPaidAt()).isEqualTo(NOW_UTC.minusSeconds(5));
		assertThat(stored.getUpdatedAt()).isEqualTo(NOW_UTC);

		assertThat(stored.getLeaseToken()).isNull();
		assertThat(stored.getLeaseUntil()).isNull();
		assertThat(stored.getNextAttemptAt()).isNull();
		assertThat(stored.getLastErrorCode()).isNull();

		verify(entityManager).refresh(stored);
		verify(payments).flush();
	}

	@Test
	@DisplayName("같은 완료 결과를 다시 저장해도 최초 완료 정보와 갱신 시각을 유지한다")
	void preservesRepeatedSuccess() {
		store.complete(preparation, success());

		LocalDateTime originalUpdatedAt = stored.getUpdatedAt();
		LocalDateTime originalPaidAt = stored.getPaidAt();

		currentTime.set(NOW.plusSeconds(100));

		boolean accepted = store.complete(preparation, success());

		assertThat(accepted).isTrue();
		assertThat(stored.getTransactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(stored.getPaidAt()).isEqualTo(originalPaidAt);
		assertThat(stored.getUpdatedAt()).isEqualTo(originalUpdatedAt);
	}

	@Test
	@DisplayName("이미 완료된 지급에 다른 거래 참조값이 오면 거절한다")
	void rejectsDifferentCompletedTransaction() {
		store.complete(preparation, success());

		WonbankSalaryPaymentResult different = new WonbankSalaryPaymentResult(ASSIGNMENT_ID, OTHER_TRANSACTION_REF,
			EMPLOYER_ACCOUNT, WORKER_ACCOUNT, AMOUNT, "KRW", success().completedAt());

		clearInvocations(payments);

		assertThatThrownBy(() -> store.complete(preparation, different)).isInstanceOf(IllegalStateException.class);

		assertThat(stored.getStatus()).isEqualTo(Status.PAID);
		assertThat(stored.getTransactionRef()).isEqualTo(TRANSACTION_REF);
		verify(payments, never()).flush();
	}

	@Test
	@DisplayName("응답 불명 시 기존 요청을 유지하고 재확인을 예약한다")
	void defersConfirmation() {
		LocalDateTime requestedAt = stored.getRequestedAt();

		boolean accepted = store.defer(preparation, "WONBANK_TIMEOUT", 30L);

		assertThat(accepted).isTrue();
		assertThat(stored.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(stored.getRequestedAt()).isEqualTo(requestedAt);
		assertThat(stored.getNextAttemptAt()).isEqualTo(NOW_UTC.plusSeconds(30));
		assertThat(stored.getLastErrorCode()).isEqualTo("WONBANK_TIMEOUT");

		assertThat(stored.getEmployerAccountRef()).isEqualTo(EMPLOYER_ACCOUNT);
		assertThat(stored.getWorkerAccountRef()).isEqualTo(WORKER_ACCOUNT);
		assertThat(stored.getEmployerGrantRef()).isEqualTo(EMPLOYER_GRANT);
		assertThat(stored.getWorkerGrantRef()).isEqualTo(WORKER_GRANT);

		assertThat(stored.getLeaseToken()).isNull();
		assertThat(stored.getLeaseUntil()).isNull();
		assertThat(stored.getTransactionRef()).isNull();
		assertThat(stored.getPaidAt()).isNull();

		verify(payments).flush();
	}

	@Test
	@DisplayName("완료된 지급은 늦은 오류 응답으로 재확인 상태가 되지 않는다")
	void doesNotDeferPaidPayment() {
		store.complete(preparation, success());

		LocalDateTime originalUpdatedAt = stored.getUpdatedAt();
		clearInvocations(payments);

		boolean accepted = store.defer(preparation, "WONBANK_TIMEOUT", 30L);

		assertThat(accepted).isFalse();
		assertThat(stored.getStatus()).isEqualTo(Status.PAID);
		assertThat(stored.getTransactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(stored.getUpdatedAt()).isEqualTo(originalUpdatedAt);
		assertThat(stored.getNextAttemptAt()).isNull();

		verify(payments, never()).flush();
	}

	@ParameterizedTest
	@CsvSource({"-1, true", "0, false", "1, false"})
	@DisplayName("선점 만료 직전까지만 성공 결과를 반영한다")
	void checksLeaseBoundary(long microsFromExpiration, boolean expectedAccepted) {
		currentTime.set(NOW.plusSeconds(50).plusNanos(microsFromExpiration * 1000L));

		boolean accepted = store.complete(preparation, success());

		assertThat(accepted).isEqualTo(expectedAccepted);

		if (expectedAccepted) {
			assertThat(stored.getStatus()).isEqualTo(Status.PAID);
			verify(payments).flush();
		} else {
			assertThat(stored.getStatus()).isEqualTo(Status.CONFIRMING);
			assertThat(stored.getTransactionRef()).isNull();
			assertThat(stored.getLeaseToken()).isEqualTo(TOKEN);
			verify(payments, never()).flush();
		}
	}

	@Test
	@DisplayName("선점 인계 후 이전 작업자의 완료와 재예약은 반영하지 않는다")
	void rejectsPreviousLeaseOwner() {
		currentTime.set(NOW.plusSeconds(50));

		LocalDateTime takeoverAt = NOW_UTC.plusSeconds(50);

		stored.claimRecovery(NEW_TOKEN, takeoverAt, takeoverAt.plusSeconds(60));

		boolean completed = store.complete(preparation, success());

		boolean deferred = store.defer(preparation, "WONBANK_TIMEOUT", 30L);

		assertThat(completed).isFalse();
		assertThat(deferred).isFalse();

		assertThat(stored.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(stored.getLeaseToken()).isEqualTo(NEW_TOKEN);
		assertThat(stored.getLeaseUntil()).isEqualTo(takeoverAt.plusSeconds(60));
		assertThat(stored.getNextAttemptAt()).isNull();
		assertThat(stored.getTransactionRef()).isNull();

		verify(payments, never()).flush();
	}

	@Test
	@DisplayName("지급 시도 번호가 바뀌면 이전 시도의 완료와 재예약을 무시한다")
	void rejectsPreviousAttempt() {
		ReflectionTestUtils.setField(stored, "paymentAttemptNumber", 2L);

		assertThat(store.complete(preparation, success())).isFalse();

		assertThat(store.defer(preparation, "WONBANK_TIMEOUT", 30L)).isFalse();

		assertThat(stored.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(stored.getTransactionRef()).isNull();
		assertThat(stored.getNextAttemptAt()).isNull();

		verify(payments, never()).flush();
	}

	@ParameterizedTest
	@ValueSource(strings = {"ASSIGNMENT", "AMOUNT", "EMPLOYER_ACCOUNT", "WORKER_ACCOUNT", "CURRENCY"})
	@DisplayName("저장된 지급 요청과 다른 성공 결과는 반영하지 않는다")
	void rejectsMismatchedResult(String mismatch) {
		WonbankSalaryPaymentResult invalid = new WonbankSalaryPaymentResult(
			"ASSIGNMENT".equals(mismatch) ? ASSIGNMENT_ID + 1L : ASSIGNMENT_ID, TRANSACTION_REF,
			"EMPLOYER_ACCOUNT".equals(mismatch) ? WORKER_ACCOUNT : EMPLOYER_ACCOUNT,
			"WORKER_ACCOUNT".equals(mismatch) ? EMPLOYER_ACCOUNT : WORKER_ACCOUNT,
			"AMOUNT".equals(mismatch) ? AMOUNT + 1L : AMOUNT, "CURRENCY".equals(mismatch) ? "USD" : "KRW",
			success().completedAt());

		assertThatThrownBy(() -> store.complete(preparation, invalid)).isInstanceOf(IllegalArgumentException.class);

		assertThat(stored.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(stored.getTransactionRef()).isNull();
		assertThat(stored.getLeaseToken()).isEqualTo(TOKEN);

		verify(payments, never()).flush();
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L, 86_401L})
	@DisplayName("허용 범위를 벗어난 재확인 간격은 거절한다")
	void rejectsInvalidRetryInterval(long seconds) {
		assertThatThrownBy(() -> store.defer(preparation, "WONBANK_TIMEOUT", seconds)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(stored.getLeaseToken()).isEqualTo(TOKEN);
		assertThat(stored.getNextAttemptAt()).isNull();
		verify(payments, never()).flush();
	}

	@Test
	@DisplayName("지급 건이 없으면 미발견 예외를 반환한다")
	void rejectsMissingPayment() {
		when(payments.findByIdForUpdate(PAYMENT_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> store.complete(preparation, success())).isInstanceOfSatisfying(
			SalaryPaymentException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.PAYMENT_NOT_FOUND));
	}

	@Test
	@DisplayName("이전 시도 차단이 확인되면 다음 시도의 READY로 전환한다")
	void allowsNextAttemptAfterResolution() {
		WonbankSalaryPaymentResolution resolution = new WonbankSalaryPaymentResolution(ASSIGNMENT_ID, 1L,
			WonbankSalaryPaymentResolution.Status.RETRY_ALLOWED, 2L, null);

		boolean accepted = store.allowNextAttempt(preparation, resolution);

		assertThat(accepted).isTrue();
		assertThat(stored.getStatus()).isEqualTo(Status.READY);
		assertThat(stored.getPaymentAttemptNumber()).isEqualTo(2L);

		assertThat(stored.getEmployerAccountRef()).isNull();
		assertThat(stored.getWorkerAccountRef()).isNull();
		assertThat(stored.getEmployerGrantRef()).isNull();
		assertThat(stored.getWorkerGrantRef()).isNull();
		assertThat(stored.getRequestedAt()).isNull();

		assertThat(stored.getLeaseToken()).isNull();
		assertThat(stored.getLeaseUntil()).isNull();
		assertThat(stored.getNextAttemptAt()).isEqualTo(NOW_UTC);

		assertThat(stored.getAmount()).isEqualTo(AMOUNT);
		assertThat(stored.getWorkAssignmentId()).isEqualTo(ASSIGNMENT_ID);

		verify(payments).flush();
	}

	@Test
	@DisplayName("선점 인계 후 늦게 받은 정리 결과는 다음 시도로 반영하지 않는다")
	void ignoresResolutionFromPreviousLeaseOwner() {
		currentTime.set(NOW.plusSeconds(50));

		stored.claimRecovery(NEW_TOKEN, NOW_UTC.plusSeconds(50), NOW_UTC.plusSeconds(110));

		WonbankSalaryPaymentResolution resolution = new WonbankSalaryPaymentResolution(ASSIGNMENT_ID, 1L,
			WonbankSalaryPaymentResolution.Status.RETRY_ALLOWED, 2L, null);

		boolean accepted = store.allowNextAttempt(preparation, resolution);

		assertThat(accepted).isFalse();
		assertThat(stored.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(stored.getPaymentAttemptNumber()).isEqualTo(1L);
		assertThat(stored.getLeaseToken()).isEqualTo(NEW_TOKEN);
		assertThat(stored.getEmployerGrantRef()).isEqualTo(EMPLOYER_GRANT);

		verify(payments, never()).flush();
	}

	private static WonbankSalaryPaymentResult success() {
		return new WonbankSalaryPaymentResult(ASSIGNMENT_ID, TRANSACTION_REF, EMPLOYER_ACCOUNT, WORKER_ACCOUNT, AMOUNT,
			"KRW", NOW_UTC.minusSeconds(5).atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}
}