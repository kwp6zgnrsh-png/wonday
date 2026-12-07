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
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.farm.salary.payment.entity.SalaryPayment;
import com.wonday.farm.salary.payment.service.SalaryPaymentPreparationService.CurrentAccounts;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.salary.payment.entity.SalaryPayment.Status;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException.Reason;
import com.wonday.farm.salary.payment.repository.SalaryPaymentRepository;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@DisplayName("급여 지급 준비 서비스 단위 테스트")
class SalaryPaymentPreparationServiceTest {

	private static final long PAYMENT_ID = 100L;
	private static final long ASSIGNMENT_ID = 31L;
	private static final long EMPLOYER_ID = 10L;
	private static final long WORKER_ID = 5L;
	private static final long AMOUNT = 120_000L;

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private static final String EMPLOYER_ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String WORKER_ACCOUNT = "22222222-2222-4222-8222-222222222222";

	private static final String EMPLOYER_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String WORKER_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String OLD_TOKEN = "55555555-5555-4555-8555-555555555555";

	private final SalaryPaymentRepository payments = mock(SalaryPaymentRepository.class);

	private final SalaryPaymentAccountReader accounts = mock(SalaryPaymentAccountReader.class);

	private final EntityManager entityManager = mock(EntityManager.class);

	private final Clock clock = mock(Clock.class);

	private final AtomicReference<Instant> currentTime = new AtomicReference<>(NOW);

	private SalaryPaymentPreparationService service;
	private SalaryPayment stored;

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenAnswer(invocation -> currentTime.get());

		service = new SalaryPaymentPreparationService(payments, accounts, entityManager, clock, 60L);

		stored = SalaryPayment.ready(ASSIGNMENT_ID, EMPLOYER_ID, WORKER_ID, AMOUNT, NOW_UTC.minusMinutes(5),
			NOW_UTC.minusMinutes(5));

		ReflectionTestUtils.setField(stored, "id", PAYMENT_ID);

		when(payments.findByWorkAssignmentIdForUpdate(ASSIGNMENT_ID)).thenReturn(Optional.of(stored));

		when(accounts.read(EMPLOYER_ID, WORKER_ID)).thenReturn(
			new SalaryPaymentAccounts(EMPLOYER_ACCOUNT, WORKER_ACCOUNT, EMPLOYER_GRANT, WORKER_GRANT));
	}

	@Test
	@DisplayName("READY 지급 건에 계좌와 동의를 고정하고 최초 요청을 선점한다")
	void preparesFirstPayment() {
		SalaryPaymentPreparation prepared = service.prepare(ASSIGNMENT_ID).orElseThrow();

		assertThat(prepared.paymentId()).isEqualTo(PAYMENT_ID);
		assertThat(prepared.paymentAttemptNumber()).isEqualTo(1L);
		assertThat(prepared.recovery()).isFalse();

		assertThat(prepared.employerAccountRef()).isEqualTo(EMPLOYER_ACCOUNT);
		assertThat(prepared.workerAccountRef()).isEqualTo(WORKER_ACCOUNT);

		assertThat(prepared.request().workAssignmentId()).isEqualTo(ASSIGNMENT_ID);
		assertThat(prepared.request().employerExternalMemberId()).isEqualTo("10");
		assertThat(prepared.request().workerExternalMemberId()).isEqualTo("5");
		assertThat(prepared.request().employerGrantRef()).isEqualTo(EMPLOYER_GRANT);
		assertThat(prepared.request().workerGrantRef()).isEqualTo(WORKER_GRANT);
		assertThat(prepared.request().amount()).isEqualTo(AMOUNT);

		assertThat(stored.getStatus()).isEqualTo(Status.CONFIRMING);
		assertThat(stored.getRequestedAt()).isEqualTo(NOW_UTC);
		assertThat(stored.getLeaseUntil()).isEqualTo(NOW_UTC.plusSeconds(60));
		assertThat(stored.getLeaseToken()).isNotBlank().isEqualTo(prepared.leaseToken());

		verify(entityManager).refresh(stored);
		verify(payments).flush();
	}

	@Test
	@DisplayName("다른 작업자의 선점이 유효하면 계좌를 읽거나 다시 선점하지 않는다")
	void skipsActiveLease() {
		seedConfirming(NOW_UTC.plusSeconds(1));

		assertThat(service.prepare(ASSIGNMENT_ID)).isEmpty();

		assertThat(stored.getLeaseToken()).isEqualTo(OLD_TOKEN);
		verifyNoInteractions(accounts);
		verify(payments, never()).flush();
	}

	@ParameterizedTest
	@CsvSource({"-1, true", "0, true", "1, false"})
	@DisplayName("선점 만료 직전에는 건너뛰고 만료 시각부터 복구를 선점한다")
	void checksLeaseExpirationBoundary(long remainingMicros, boolean expectedRecovery) {
		seedConfirming(NOW_UTC.plusNanos(remainingMicros * 1000L));

		Optional<SalaryPaymentPreparation> result = service.prepare(ASSIGNMENT_ID);

		assertThat(result.isPresent()).isEqualTo(expectedRecovery);

		if (expectedRecovery) {
			SalaryPaymentPreparation prepared = result.orElseThrow();

			assertThat(prepared.recovery()).isTrue();
			assertThat(prepared.leaseToken()).isNotEqualTo(OLD_TOKEN);
			assertThat(stored.getLeaseUntil()).isEqualTo(NOW_UTC.plusSeconds(60));

			verify(payments).flush();
		} else {
			assertThat(stored.getLeaseToken()).isEqualTo(OLD_TOKEN);
			verify(payments, never()).flush();
		}

		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("복구는 현재 계좌 설정을 읽지 않고 최초 계좌와 동의를 유지한다")
	void recoveryPreservesOriginalRequest() {
		seedConfirming(NOW_UTC);

		LocalDateTime originalRequestedAt = stored.getRequestedAt();

		SalaryPaymentPreparation prepared = service.prepare(ASSIGNMENT_ID).orElseThrow();

		assertThat(prepared.recovery()).isTrue();
		assertThat(prepared.employerAccountRef()).isEqualTo(EMPLOYER_ACCOUNT);
		assertThat(prepared.workerAccountRef()).isEqualTo(WORKER_ACCOUNT);
		assertThat(prepared.request().employerGrantRef()).isEqualTo(EMPLOYER_GRANT);
		assertThat(prepared.request().workerGrantRef()).isEqualTo(WORKER_GRANT);
		assertThat(prepared.request().amount()).isEqualTo(AMOUNT);

		assertThat(stored.getRequestedAt()).isEqualTo(originalRequestedAt);
		assertThat(stored.getPaymentAttemptNumber()).isEqualTo(1L);

		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("재확인 예정 시각 전에는 만료된 선점도 가져오지 않는다")
	void waitsUntilNextAttempt() {
		seedConfirming(NOW_UTC.minusSeconds(1));

		ReflectionTestUtils.setField(stored, "nextAttemptAt", NOW_UTC.plusSeconds(30));

		assertThat(service.prepare(ASSIGNMENT_ID)).isEmpty();

		assertThat(stored.getLeaseToken()).isEqualTo(OLD_TOKEN);
		verifyNoInteractions(accounts);
		verify(payments, never()).flush();
	}

	@Test
	@DisplayName("계좌 잠금 대기 후 시각으로 요청과 선점 만료를 기록한다")
	void usesTimeAfterAccountLocks() {
		when(accounts.read(EMPLOYER_ID, WORKER_ID)).thenAnswer(invocation -> {
			currentTime.set(NOW.plusSeconds(5));

			return new SalaryPaymentAccounts(EMPLOYER_ACCOUNT, WORKER_ACCOUNT, EMPLOYER_GRANT, WORKER_GRANT);
		});

		service.prepare(ASSIGNMENT_ID).orElseThrow();

		assertThat(stored.getRequestedAt()).isEqualTo(NOW_UTC.plusSeconds(5));
		assertThat(stored.getLeaseUntil()).isEqualTo(NOW_UTC.plusSeconds(65));
	}

	@Test
	@DisplayName("계좌 동의 검증이 실패하면 READY와 미요청 상태를 유지한다")
	void preservesReadyWhenAccountValidationFails() {
		SalaryPaymentException failure = new SalaryPaymentException(Reason.ACCOUNT_NOT_AVAILABLE);

		when(accounts.read(EMPLOYER_ID, WORKER_ID)).thenThrow(failure);

		assertThatThrownBy(() -> service.prepare(ASSIGNMENT_ID)).isSameAs(failure);

		assertThat(stored.getStatus()).isEqualTo(Status.READY);
		assertThat(stored.getRequestedAt()).isNull();
		assertThat(stored.getEmployerAccountRef()).isNull();
		assertThat(stored.getWorkerAccountRef()).isNull();
		assertThat(stored.getEmployerGrantRef()).isNull();
		assertThat(stored.getWorkerGrantRef()).isNull();
		assertThat(stored.getLeaseToken()).isNull();
		assertThat(stored.getLeaseUntil()).isNull();

		verify(payments, never()).flush();
	}

	@Test
	@DisplayName("급여 지급 건이 없으면 미발견 예외를 반환한다")
	void rejectsMissingPayment() {
		when(payments.findByWorkAssignmentIdForUpdate(ASSIGNMENT_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.prepare(ASSIGNMENT_ID)).isInstanceOfSatisfying(SalaryPaymentException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.PAYMENT_NOT_FOUND));

		verifyNoInteractions(accounts);
		verifyNoInteractions(entityManager);
	}

	@Test
	@DisplayName("잘못된 근로배정 ID는 저장소 조회 전에 거절한다")
	void rejectsInvalidAssignmentId() {
		assertThatThrownBy(() -> service.prepare(0L)).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(payments);
		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("현재 계좌와 동의가 같으면 교체 대상으로 보지 않는다")
	void unchangedAccountIsNotReplacement() {
		SalaryPaymentPreparation preparation = replacementPreparation();

		assertThat(service.checkCurrentAccounts(preparation)).isEqualTo(CurrentAccounts.UNCHANGED);
		verify(payments, never()).flush();
	}

	@ParameterizedTest
	@CsvSource({"EMPLOYER_ACCOUNT", "WORKER_ACCOUNT", "EMPLOYER_GRANT", "WORKER_GRANT"})
	@DisplayName("출금·수령 계좌나 동의 중 하나라도 변경되면 기존 요청을 유지하며 교체를 감지한다")
	void detectsChangedAccountOrGrant(String changed) {
		SalaryPaymentPreparation preparation = replacementPreparation();
		String replacement = "66666666-6666-4666-8666-666666666666";
		when(accounts.findAvailable(EMPLOYER_ID, WORKER_ID)).thenReturn(Optional.of(new SalaryPaymentAccounts(
			changed.equals("EMPLOYER_ACCOUNT") ? replacement : EMPLOYER_ACCOUNT,
			changed.equals("WORKER_ACCOUNT") ? replacement : WORKER_ACCOUNT,
			changed.equals("EMPLOYER_GRANT") ? replacement : EMPLOYER_GRANT,
			changed.equals("WORKER_GRANT") ? replacement : WORKER_GRANT)));

		assertThat(service.checkCurrentAccounts(preparation)).isEqualTo(CurrentAccounts.CHANGED);
		assertThat(stored.getEmployerAccountRef()).isEqualTo(EMPLOYER_ACCOUNT);
		assertThat(stored.getWorkerAccountRef()).isEqualTo(WORKER_ACCOUNT);
		assertThat(stored.getEmployerGrantRef()).isEqualTo(EMPLOYER_GRANT);
		assertThat(stored.getWorkerGrantRef()).isEqualTo(WORKER_GRANT);
		assertThat(stored.getPaymentAttemptNumber()).isEqualTo(1L);
		verify(payments, never()).flush();
	}

	@Test
	@DisplayName("사용 가능한 현재 계좌가 없으면 재전송할 수 없는 상태로 구분한다")
	void unavailableAccountIsNotReplacement() {
		SalaryPaymentPreparation preparation = replacementPreparation();
		when(accounts.findAvailable(EMPLOYER_ID, WORKER_ID)).thenReturn(Optional.empty());

		assertThat(service.checkCurrentAccounts(preparation)).isEqualTo(CurrentAccounts.UNAVAILABLE);
		assertThat(stored.getEmployerGrantRef()).isEqualTo(EMPLOYER_GRANT);
	}

	@Test
	@DisplayName("계좌 잠금 대기 중 선점이 만료되면 동의 변경을 반영하지 않는다")
	void rechecksLeaseAfterAccountRead() {
		SalaryPaymentPreparation preparation = replacementPreparation();
		when(accounts.findAvailable(EMPLOYER_ID, WORKER_ID)).thenAnswer(invocation -> {
			currentTime.set(NOW.plusSeconds(60));
			return Optional.of(new SalaryPaymentAccounts(EMPLOYER_ACCOUNT, WORKER_ACCOUNT,
				"66666666-6666-4666-8666-666666666666", WORKER_GRANT));
		});

		assertThat(service.checkCurrentAccounts(preparation)).isEqualTo(CurrentAccounts.STALE);
	}

	@Test
	@DisplayName("다른 작업자가 선점했으면 현재 계좌를 읽지 않는다")
	void rejectsReplacementFromStaleLease() {
		SalaryPaymentPreparation preparation = replacementPreparation();
		ReflectionTestUtils.setField(stored, "leaseToken", "77777777-7777-4777-8777-777777777777");

		assertThat(service.checkCurrentAccounts(preparation)).isEqualTo(CurrentAccounts.STALE);
		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("다음 지급 시도를 준비하면 원뱅킹 요청에도 새 시도 번호를 전달한다")
	void includesCurrentAttemptInNewRequest() {
		ReflectionTestUtils.setField(stored, "paymentAttemptNumber", 2L);

		SalaryPaymentPreparation preparation = service.prepare(ASSIGNMENT_ID).orElseThrow();

		assertThat(preparation.paymentAttemptNumber()).isEqualTo(2L);
		assertThat(preparation.request().attemptNumber()).isEqualTo(2L);
	}

	private SalaryPaymentPreparation replacementPreparation() {
		seedConfirming(NOW_UTC.plusSeconds(60));
		when(payments.findByIdForUpdate(PAYMENT_ID)).thenReturn(Optional.of(stored));
		when(accounts.findAvailable(EMPLOYER_ID, WORKER_ID)).thenReturn(Optional.of(
			new SalaryPaymentAccounts(EMPLOYER_ACCOUNT, WORKER_ACCOUNT, EMPLOYER_GRANT, WORKER_GRANT)));
		return new SalaryPaymentPreparation(PAYMENT_ID, 1L, OLD_TOKEN, true, EMPLOYER_ACCOUNT, WORKER_ACCOUNT,
			new WonbankSalaryPaymentRequest(ASSIGNMENT_ID, "10", "5", EMPLOYER_GRANT, WORKER_GRANT, AMOUNT, 1L));
	}

	private void seedConfirming(LocalDateTime leaseUntil) {
		stored.beginRequest(EMPLOYER_ACCOUNT, WORKER_ACCOUNT, EMPLOYER_GRANT, WORKER_GRANT, OLD_TOKEN,
			NOW_UTC.minusMinutes(2), leaseUntil);
	}
}
