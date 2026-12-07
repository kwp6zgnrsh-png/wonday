package com.wonday.farm.salary.payment.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.salary.client.WonbankSalaryPaymentClient;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResolution;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException.Reason;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException;
import com.wonday.farm.salary.payment.service.SalaryPaymentExecutionService.Outcome;
import com.wonday.farm.salary.payment.service.SalaryPaymentPreparationService.CurrentAccounts;

/* kwp6zgnrsh */
@DisplayName("급여 지급 실행 서비스 단위 테스트")
class SalaryPaymentExecutionServiceTest {

	private static final long ASSIGNMENT_ID = 31L;
	private static final long AMOUNT = 120_000L;

	private static final String EMPLOYER_ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String WORKER_ACCOUNT = "22222222-2222-4222-8222-222222222222";

	private static final String EMPLOYER_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String WORKER_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String TOKEN = "55555555-5555-4555-8555-555555555555";

	private static final String TRANSACTION_REF = "66666666-6666-4666-8666-666666666666";

	private final SalaryPaymentPreparationService preparations = mock(SalaryPaymentPreparationService.class);

	private final WonbankSalaryPaymentClient bank = mock(WonbankSalaryPaymentClient.class);

	private final SalaryPaymentResultStore results = mock(SalaryPaymentResultStore.class);

	private final SalaryPaymentExecutionService service = new SalaryPaymentExecutionService(preparations, bank, results,
		30L);

	private SalaryPaymentPreparation preparation;
	private WonbankSalaryPaymentResult success;

	@BeforeEach
	void setUp() {
		success = new WonbankSalaryPaymentResult(ASSIGNMENT_ID, TRANSACTION_REF, EMPLOYER_ACCOUNT, WORKER_ACCOUNT,
			AMOUNT, "KRW", OffsetDateTime.parse("2026-12-07T12:00:00+09:00"));

		prepare(false);
		when(preparations.checkCurrentAccounts(any())).thenReturn(CurrentAccounts.UNCHANGED);

		when(results.complete(any(), any())).thenReturn(true);

		when(results.defer(any(), anyString(), eq(30L))).thenReturn(true);
	}

	@Test
	@DisplayName("최초 실행은 지급을 요청하고 성공 결과를 저장한다")
	void executesFirstPayment() {
		stubPaymentSuccess();

		Outcome outcome = service.execute(ASSIGNMENT_ID);

		assertThat(outcome).isEqualTo(Outcome.COMPLETED);

		InOrder order = inOrder(preparations, bank, results);

		order.verify(preparations).prepare(ASSIGNMENT_ID);
		order.verify(bank).pay(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
		order.verify(results).complete(preparation, success);

		verify(bank, never()).find(anyLong(), anyLong(), anyString(), anyString());
	}

	@Test
	@DisplayName("선점할 작업이 없으면 원뱅킹과 결과 저장을 호출하지 않는다")
	void skipsUnclaimedPayment() {
		when(preparations.prepare(ASSIGNMENT_ID)).thenReturn(Optional.empty());

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.SKIPPED);

		verifyNoInteractions(bank);
		verifyNoInteractions(results);
	}

	@Test
	@DisplayName("복구 조회에서 성공이 확인되면 재출금 없이 결과만 저장한다")
	void recoversExistingSuccess() {
		prepare(true);

		when(bank.find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(Optional.of(success));

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.COMPLETED);

		verify(results).complete(preparation, success);
		verify(preparations, never()).checkCurrentAccounts(any());

		verify(bank, never()).pay(any(), anyString(), anyString());
	}

	@Test
	@DisplayName("복구 조회가 미발견이고 현재 계좌가 같으면 최초 요청을 재전송한다")
	void resendsOriginalRequestAfterNotFound() {
		prepare(true);

		when(bank.find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(Optional.empty());

		stubPaymentSuccess();

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.COMPLETED);

		InOrder order = inOrder(bank, preparations, results);

		order.verify(bank).find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
		order.verify(preparations).checkCurrentAccounts(preparation);

		order.verify(bank).pay(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT);

		order.verify(results).complete(preparation, success);
	}

	@Test
	@DisplayName("지급 타임아웃은 즉시 재출금하지 않고 재확인을 예약한다")
	void defersAfterPaymentTimeout() {
		when(bank.pay(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.CONFIRMING);

		verify(results).defer(preparation, "WONBANK_TIMEOUT", 30L);

		verify(results, never()).complete(any(), any());

		verify(bank, never()).find(anyLong(), anyLong(), anyString(), anyString());
	}

	@Test
	@DisplayName("거래 조회가 실패하면 미발견으로 간주해 지급을 요청하지 않는다")
	void doesNotPayAfterQueryFailure() {
		prepare(true);

		when(bank.find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TRANSPORT_ERROR));

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.CONFIRMING);

		verify(results).defer(preparation, "WONBANK_TRANSPORT_ERROR", 30L);

		verify(bank, never()).pay(any(), anyString(), anyString());
	}

	@ParameterizedTest
	@CsvSource({"INVALID_REQUEST, WONBANK_SALARY_INVALID_REQUEST", "NOT_AUTHORIZED, WONBANK_SALARY_NOT_AUTHORIZED",
		"CONFLICT, WONBANK_SALARY_CONFLICT", "AUTHENTICATION_FAILED, WONBANK_SALARY_AUTHENTICATION_FAILED",
		"UNAVAILABLE, WONBANK_SALARY_UNAVAILABLE"})
	@DisplayName("원뱅킹 업무 거절은 기존 요청을 유지하며 재확인을 예약한다")
	void defersBusinessRejection(Reason reason, String errorCode) {
		when(bank.pay(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenThrow(
			new WonbankSalaryPaymentException(reason));

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.CONFIRMING);

		verify(results).defer(preparation, errorCode, 30L);
		verify(results, never()).complete(any(), any());
	}

	@Test
	@DisplayName("결과 저장 시 선점이 유효하지 않으면 이전 작업 결과로 처리한다")
	void reportsStaleCompletion() {
		stubPaymentSuccess();

		when(results.complete(preparation, success)).thenReturn(false);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.STALE);

		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("재확인 예약 시 선점이 유효하지 않으면 이전 작업 결과로 처리한다")
	void reportsStaleDeferral() {
		when(bank.pay(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));

		when(results.defer(preparation, "WONBANK_TIMEOUT", 30L)).thenReturn(false);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.STALE);
	}

	@Test
	@DisplayName("완료 결과 DB 저장 오류를 통신 오류로 바꾸지 않고 전달한다")
	void propagatesResultStoreFailure() {
		stubPaymentSuccess();

		IllegalStateException failure = new IllegalStateException("완료 결과 저장 실패");

		when(results.complete(preparation, success)).thenThrow(failure);

		assertThatThrownBy(() -> service.execute(ASSIGNMENT_ID)).isSameAs(failure);

		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("계좌가 준비되지 않으면 READY 지급 건의 재시도를 예약한다")
	void schedulesReadyPaymentWhenAccountIsUnavailable() {
		when(preparations.prepare(ASSIGNMENT_ID)).thenThrow(
			new SalaryPaymentException(SalaryPaymentException.Reason.ACCOUNT_NOT_AVAILABLE));

		when(results.deferReady(ASSIGNMENT_ID, "SALARY_ACCOUNT_NOT_AVAILABLE", 30L)).thenReturn(true);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.SKIPPED);

		verify(results).deferReady(ASSIGNMENT_ID, "SALARY_ACCOUNT_NOT_AVAILABLE", 30L);

		verifyNoInteractions(bank);
	}

	@Test
	@DisplayName("지급 건이 없으면 재예약 없이 실행을 건너뛴다")
	void skipsMissingPayment() {
		when(preparations.prepare(ASSIGNMENT_ID)).thenThrow(
			new SalaryPaymentException(SalaryPaymentException.Reason.PAYMENT_NOT_FOUND));

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.SKIPPED);

		verifyNoInteractions(bank);
		verifyNoInteractions(results);
	}

	@Test
	@DisplayName("READY 재예약 전에 상태가 바뀌면 이전 작업 결과로 처리한다")
	void reportsStaleReadyDeferral() {
		when(preparations.prepare(ASSIGNMENT_ID)).thenThrow(
			new SalaryPaymentException(SalaryPaymentException.Reason.ACCOUNT_NOT_AVAILABLE));

		when(results.deferReady(ASSIGNMENT_ID, "SALARY_ACCOUNT_NOT_AVAILABLE", 30L)).thenReturn(false);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.STALE);

		verifyNoInteractions(bank);
	}

	@ParameterizedTest
	@EnumSource(value = Reason.class, names = {"NOT_AUTHORIZED", "CONFLICT"})
	@DisplayName("새 동의가 있으면 거절된 이전 시도를 정리한 뒤 다음 시도를 허용한다")
	void resolvesRejectedAttemptWithReplacement(Reason reason) {
		rejectPayment(reason);
		when(preparations.checkCurrentAccounts(preparation))
			.thenReturn(CurrentAccounts.UNCHANGED, CurrentAccounts.CHANGED);
		WonbankSalaryPaymentResolution resolution = retryAllowedResolution();
		when(bank.resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(resolution);
		when(results.allowNextAttempt(preparation, resolution)).thenReturn(true);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.RETRY_READY);

		InOrder order = inOrder(preparations, bank, results);
		order.verify(bank).pay(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
		order.verify(preparations).checkCurrentAccounts(preparation);
		order.verify(bank).resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
		order.verify(results).allowNextAttempt(preparation, resolution);
		verify(results, never()).complete(any(), any());
		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("정리 결과가 지급 완료이면 기존 결과만 저장하고 다음 시도를 만들지 않는다")
	void savesPaidResolution() {
		rejectPayment(Reason.NOT_AUTHORIZED);
		when(preparations.checkCurrentAccounts(preparation))
			.thenReturn(CurrentAccounts.UNCHANGED, CurrentAccounts.CHANGED);
		when(bank.resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(
			new WonbankSalaryPaymentResolution(ASSIGNMENT_ID, 1L,
				WonbankSalaryPaymentResolution.Status.PAID, null, success));

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.COMPLETED);
		verify(results).complete(preparation, success);
		verify(results, never()).allowNextAttempt(any(), any());
	}

	@Test
	@DisplayName("이전 시도가 차단됐으면 현재 계좌 설정과 관계없이 정리 결과를 회수한다")
	void resolvesBlockedAttemptWithoutReplacement() {
		prepare(true);
		when(bank.find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(Optional.empty());
		rejectPayment(Reason.ATTEMPT_BLOCKED);
		WonbankSalaryPaymentResolution resolution = retryAllowedResolution();
		when(bank.resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(resolution);
		when(results.allowNextAttempt(preparation, resolution)).thenReturn(true);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.RETRY_READY);
		verify(preparations, times(1)).checkCurrentAccounts(preparation);
		verify(results).allowNextAttempt(preparation, resolution);
	}

	@Test
	@DisplayName("정리 통신 타임아웃은 기존 요청으로 재확인을 예약한다")
	void defersResolutionTimeout() {
		rejectPayment(Reason.ATTEMPT_BLOCKED);
		when(bank.resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.CONFIRMING);
		verify(results).defer(preparation, "WONBANK_RESOLUTION_TIMEOUT", 30L);
		verify(results, never()).allowNextAttempt(any(), any());
		verify(results, never()).complete(any(), any());
	}

	@Test
	@DisplayName("다음 시도 저장 오류는 통신 오류로 바꾸지 않고 전달한다")
	void propagatesNextAttemptStoreFailure() {
		rejectPayment(Reason.ATTEMPT_BLOCKED);
		WonbankSalaryPaymentResolution resolution = retryAllowedResolution();
		when(bank.resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(resolution);
		IllegalStateException failure = new IllegalStateException("다음 시도 저장 실패");
		when(results.allowNextAttempt(preparation, resolution)).thenThrow(failure);

		assertThatThrownBy(() -> service.execute(ASSIGNMENT_ID)).isSameAs(failure);
		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("정리 결과 저장 시 선점이 바뀌면 이전 작업 결과로 처리한다")
	void reportsStaleResolution() {
		rejectPayment(Reason.ATTEMPT_BLOCKED);
		WonbankSalaryPaymentResolution resolution = retryAllowedResolution();
		when(bank.resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(resolution);
		when(results.allowNextAttempt(preparation, resolution)).thenReturn(false);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.STALE);
		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@ParameterizedTest
	@EnumSource(value = CurrentAccounts.class, names = {"CHANGED", "UNAVAILABLE"})
	@DisplayName("거래 미발견 후 계좌가 해제·변경됐으면 지급 POST 없이 이전 시도부터 정리한다")
	void resolvesBeforeResendingChangedOrUnavailableAccount(CurrentAccounts current) {
		prepare(true);
		when(bank.find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(Optional.empty());
		when(preparations.checkCurrentAccounts(preparation)).thenReturn(current);
		WonbankSalaryPaymentResolution resolution = retryAllowedResolution();
		when(bank.resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(resolution);
		when(results.allowNextAttempt(preparation, resolution)).thenReturn(true);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.RETRY_READY);
		InOrder order = inOrder(bank, preparations, results);
		order.verify(bank).find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
		order.verify(preparations).checkCurrentAccounts(preparation);
		order.verify(bank).resolve(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
		order.verify(results).allowNextAttempt(preparation, resolution);
		verify(bank, never()).pay(any(), anyString(), anyString());
	}

	@Test
	@DisplayName("재전송 전 선점이 만료됐으면 지급과 정리를 모두 건너뛴다")
	void skipsResendFromStaleLease() {
		prepare(true);
		when(bank.find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(Optional.empty());
		when(preparations.checkCurrentAccounts(preparation)).thenReturn(CurrentAccounts.STALE);

		assertThat(service.execute(ASSIGNMENT_ID)).isEqualTo(Outcome.STALE);
		verify(bank, never()).pay(any(), anyString(), anyString());
		verify(bank, never()).resolve(any(), anyString(), anyString());
		verifyNoInteractions(results);
	}

	private void rejectPayment(Reason reason) {
		when(bank.pay(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT))
			.thenThrow(new WonbankSalaryPaymentException(reason));
	}

	private WonbankSalaryPaymentResolution retryAllowedResolution() {
		return new WonbankSalaryPaymentResolution(ASSIGNMENT_ID, 1L,
			WonbankSalaryPaymentResolution.Status.RETRY_ALLOWED, 2L, null);
	}

	private void prepare(boolean recovery) {
		preparation = new SalaryPaymentPreparation(100L, 1L, TOKEN, recovery, EMPLOYER_ACCOUNT, WORKER_ACCOUNT,
			new WonbankSalaryPaymentRequest(ASSIGNMENT_ID, "10", "5", EMPLOYER_GRANT, WORKER_GRANT, AMOUNT));

		when(preparations.prepare(ASSIGNMENT_ID)).thenReturn(Optional.of(preparation));
	}

	private void stubPaymentSuccess() {
		when(bank.pay(preparation.request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT)).thenReturn(success);
	}
}
