package com.wonday.insurance.payout;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.banking.WonbankClaimPayoutClient;
import com.wonday.insurance.banking.WonbankClaimPayoutException;
import com.wonday.insurance.banking.WonbankClaimPayoutRequest;
import com.wonday.insurance.banking.WonbankClaimPayoutResolutionClient;
import com.wonday.insurance.banking.WonbankClaimPayoutResolutionResponse;
import com.wonday.insurance.banking.WonbankClaimPayoutResponse;
import com.wonday.insurance.banking.WonbankClaimPayoutTransactionQueryClient;
import com.wonday.insurance.banking.WonbankClaimPayoutTransactionResponse;
import com.wonday.insurance.banking.WonbankClaimPayoutTransactionResponse.Status;
import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.payout.InsurancePayoutPlan.Execute;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("보험금 지급 실행 서비스 단위 테스트")
class InsurancePayoutExecutionServiceTest {

	private static final long CLAIM_ID = 10L;
	private static final long PAYOUT_ID = 100L;
	private static final long AMOUNT = 28_460L;

	private static final String ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String GRANT = "22222222-2222-4222-8222-222222222222";

	private static final String TRANSACTION = "33333333-3333-4333-8333-333333333333";

	private static final String INSURER = "44444444-4444-4444-8444-444444444444";

	private static final String LEASE = "55555555-5555-4555-8555-555555555555";

	private static final OffsetDateTime REQUESTED_AT = OffsetDateTime.parse("2026-12-06T12:00:00+09:00");

	private static final OffsetDateTime COMPLETED_AT = REQUESTED_AT.plusSeconds(1);

	@Mock
	private InsurancePayoutPreparationService preparations;

	@Mock
	private WonbankClaimPayoutClient payments;

	@Mock
	private WonbankClaimPayoutTransactionQueryClient queries;

	@Mock
	private InsurancePayoutResultStore results;

	@Mock
	private WonbankClaimPayoutResolutionClient resolutions;

	private InsurancePayoutExecutionService service;

	@BeforeEach
	void setUp() {
		service = new InsurancePayoutExecutionService(preparations, payments, queries, results, resolutions);
	}

	@Test
	@DisplayName("신규 지급은 준비·지급 요청·결과 저장 순서로 실행한다")
	void executesNewPayment() {
		Execute plan = stubPlan(false);
		WonbankClaimPayoutResponse response = paymentResponse();

		when(payments.pay(plan.request(), ACCOUNT)).thenReturn(response);

		when(results.complete(plan, response)).thenReturn(true);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertPaid(result);

		InOrder order = inOrder(preparations, payments, results);

		order.verify(preparations).prepare(CLAIM_ID);
		order.verify(payments).pay(plan.request(), ACCOUNT);
		order.verify(results).complete(plan, response);

		verifyNoInteractions(queries);
	}

	@Test
	@DisplayName("POST 응답이 끊겨도 조회에서 성공을 확인하면 완료한다")
	void recoversSuccessAfterPostTimeout() {
		Execute plan = stubPlan(false);

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(timeout());

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.of(transaction(Status.SUCCEEDED)));

		when(results.complete(plan, paymentResponse())).thenReturn(true);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertPaid(result);

		verify(payments).pay(plan.request(), ACCOUNT);
		verify(queries).find(plan.request(), ACCOUNT);

		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("POST 응답 불명과 조회 미발견이 겹치면 추가 POST 없이 재확인한다")
	void defersWhenPostOutcomeIsUnknown() {
		Execute plan = stubPlan(false);

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(timeout());

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		// 기본 verify는 호출 횟수 1회를 검증한다.
		verify(payments).pay(plan.request(), ACCOUNT);

		verify(results).defer(plan, "WONBANK_PAYOUT_UNAVAILABLE", 30L);

		verify(results, never()).complete(any(), any());

		// 시간 초과와 조회 미발견만으로는 이전 시도를 정리하지 않는다.
		verifyNoInteractions(resolutions);

		verify(results, never()).allowNextAttempt(any(), any());
	}

	@Test
	@DisplayName("복구 조회에서 성공 거래를 찾으면 POST 없이 완료한다")
	void completesRecoveryWithoutPosting() {
		Execute plan = stubPlan(true);

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.of(transaction(Status.SUCCEEDED)));

		when(results.complete(plan, paymentResponse())).thenReturn(true);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertPaid(result);

		verifyNoInteractions(payments);
		verify(results).complete(plan, paymentResponse());
	}

	@Test
	@DisplayName("복구 조회가 미발견이면 기존 요청 그대로 지급을 재전송한다")
	void resendsOriginalRequestAfterMissingRecovery() {
		Execute plan = stubPlan(true);
		WonbankClaimPayoutResponse response = paymentResponse();

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		when(payments.pay(plan.request(), ACCOUNT)).thenReturn(response);

		when(results.complete(plan, response)).thenReturn(true);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertPaid(result);

		InOrder order = inOrder(queries, payments, results);

		order.verify(queries).find(plan.request(), ACCOUNT);
		order.verify(payments).pay(plan.request(), ACCOUNT);
		order.verify(results).complete(plan, response);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"REQUESTED", "PROCESSING", "FAILED"})
	@DisplayName("이미 존재하는 미완료·실패 거래에는 새 POST를 보내지 않는다")
	void doesNotPostForExistingTransaction(Status status) {
		Execute plan = stubPlan(true);

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.of(transaction(status)));

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		String expectedCode = status == Status.FAILED ? "WONBANK_PAYOUT_FAILED" : "WONBANK_PAYOUT_PROCESSING";

		verify(results).defer(plan, expectedCode, 30L);

		verifyNoInteractions(payments);
		verify(results, never()).complete(any(), any());
	}

	@Test
	@DisplayName("조회 자체가 시간 초과되면 거래 미발견으로 판단하지 않는다")
	void doesNotPostAfterQueryTimeout() {
		Execute plan = stubPlan(true);

		when(queries.find(plan.request(), ACCOUNT)).thenThrow(timeout());

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		verifyNoInteractions(payments);

		verify(results).defer(plan, "WONBANK_PAYOUT_QUERY_UNAVAILABLE", 30L);
	}

	@ParameterizedTest
	@EnumSource(value = WonbankClaimPayoutException.Reason.class, names = {"NOT_AUTHORIZED", "CONFLICT"})
	@DisplayName("지급 거절 후 거래가 없으면 이전 시도를 정리하고 다음 시도를 허용한다")
	void resolvesRejectedAttempt(WonbankClaimPayoutException.Reason reason) {
		Execute plan = stubPlan(false);

		WonbankClaimPayoutResolutionResponse resolution = retryAllowedResponse();

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(new WonbankClaimPayoutException(reason));

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		when(resolutions.resolve(plan.request(), ACCOUNT)).thenReturn(resolution);

		when(results.allowNextAttempt(plan, resolution)).thenReturn(true);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		InOrder order = inOrder(payments, queries, resolutions, results);

		order.verify(payments).pay(plan.request(), ACCOUNT);
		order.verify(queries).find(plan.request(), ACCOUNT);
		order.verify(resolutions).resolve(plan.request(), ACCOUNT);
		order.verify(results).allowNextAttempt(plan, resolution);

		// 새 동의를 읽고 지급하는 것은 다음 배치에서 진행한다.
		verify(payments, times(1)).pay(any(), anyString());

		verify(results, never()).complete(any(), any());
		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("거래 조회 직후 이전 지급이 성공했으면 정리 응답의 성공 거래를 반영한다")
	void completesDelayedSuccessReturnedByResolution() {
		Execute plan = stubPlan(false);

		WonbankClaimPayoutResponse payment = paymentResponse();

		WonbankClaimPayoutResolutionResponse resolution = new WonbankClaimPayoutResolutionResponse(PAYOUT_ID, 1L,
			WonbankClaimPayoutResolutionResponse.Status.PAID, null, payment);

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(
			new WonbankClaimPayoutException(WonbankClaimPayoutException.Reason.NOT_AUTHORIZED));

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		when(resolutions.resolve(plan.request(), ACCOUNT)).thenReturn(resolution);

		when(results.complete(plan, payment)).thenReturn(true);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertPaid(result);

		InOrder order = inOrder(payments, queries, resolutions, results);

		order.verify(payments).pay(plan.request(), ACCOUNT);
		order.verify(queries).find(plan.request(), ACCOUNT);
		order.verify(resolutions).resolve(plan.request(), ACCOUNT);
		order.verify(results).complete(plan, payment);

		verify(results, never()).allowNextAttempt(any(), any());
		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("이전 시도 정리 응답이 끊기면 요청을 초기화하지 않고 재확인한다")
	void preservesSnapshotWhenResolutionTimesOut() {
		Execute plan = stubPlan(false);

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(
			new WonbankClaimPayoutException(WonbankClaimPayoutException.Reason.NOT_AUTHORIZED));

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		when(resolutions.resolve(plan.request(), ACCOUNT)).thenThrow(timeout());

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		verify(results).defer(plan, "WONBANK_PAYOUT_RESOLUTION_UNAVAILABLE", 30L);

		verify(results, never()).allowNextAttempt(any(), any());
		verify(results, never()).complete(any(), any());
	}

	@Test
	@DisplayName("원뱅킹이 이전 시도 정리를 거절하면 기존 요청으로 재확인한다")
	void preservesSnapshotWhenResolutionIsRejected() {
		Execute plan = stubPlan(false);

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(
			new WonbankClaimPayoutException(WonbankClaimPayoutException.Reason.NOT_AUTHORIZED));

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		when(resolutions.resolve(plan.request(), ACCOUNT)).thenThrow(
			new WonbankClaimPayoutException(WonbankClaimPayoutException.Reason.CONFLICT));

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		verify(results).defer(plan, "WONBANK_PAYOUT_CONFLICT", 30L);

		verify(results, never()).allowNextAttempt(any(), any());
		verify(results, never()).complete(any(), any());
	}

	@Test
	@DisplayName("복구 중 기존 요청이 거절되면 정리 API를 호출하며 새 요청을 반복하지 않는다")
	void resolvesRejectedRecoveryWithoutPostingAgain() {
		Execute plan = stubPlan(true);

		WonbankClaimPayoutResolutionResponse resolution = retryAllowedResponse();

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(
			new WonbankClaimPayoutException(WonbankClaimPayoutException.Reason.NOT_AUTHORIZED));

		when(resolutions.resolve(plan.request(), ACCOUNT)).thenReturn(resolution);

		when(results.allowNextAttempt(plan, resolution)).thenReturn(true);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		InOrder order = inOrder(queries, payments, resolutions, results);

		// 복구에서는 먼저 조회하고 기존 요청을 한 번 재전송한다.
		order.verify(queries).find(plan.request(), ACCOUNT);
		order.verify(payments).pay(plan.request(), ACCOUNT);

		// 재전송이 거절되면 다시 조회한 뒤 이전 시도를 정리한다.
		order.verify(queries).find(plan.request(), ACCOUNT);
		order.verify(resolutions).resolve(plan.request(), ACCOUNT);
		order.verify(results).allowNextAttempt(plan, resolution);

		verify(payments, times(1)).pay(any(), anyString());
		verify(queries, times(2)).find(plan.request(), ACCOUNT);

		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("재시도 허용 결과의 DB 저장 실패는 통신 장애로 바꾸지 않는다")
	void propagatesNextAttemptStoreFailure() {
		Execute plan = stubPlan(false);

		WonbankClaimPayoutResolutionResponse resolution = retryAllowedResponse();

		RuntimeException databaseFailure = new IllegalStateException("다음 지급 시도 저장 실패");

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(
			new WonbankClaimPayoutException(WonbankClaimPayoutException.Reason.NOT_AUTHORIZED));

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		when(resolutions.resolve(plan.request(), ACCOUNT)).thenReturn(resolution);

		when(results.allowNextAttempt(plan, resolution)).thenThrow(databaseFailure);

		assertThatThrownBy(() -> service.executeApproved(CLAIM_ID)).isSameAs(databaseFailure);

		verify(results, never()).defer(any(), anyString(), anyLong());
		verify(results, never()).complete(any(), any());
	}

	@Test
	@DisplayName("선점을 잃어 다음 시도 전환이 반영되지 않아도 추가 지급하지 않는다")
	void doesNotPayAgainWhenNextAttemptWasNotApplied() {
		Execute plan = stubPlan(false);

		WonbankClaimPayoutResolutionResponse resolution = retryAllowedResponse();

		when(payments.pay(plan.request(), ACCOUNT)).thenThrow(
			new WonbankClaimPayoutException(WonbankClaimPayoutException.Reason.NOT_AUTHORIZED));

		when(queries.find(plan.request(), ACCOUNT)).thenReturn(Optional.empty());

		when(resolutions.resolve(plan.request(), ACCOUNT)).thenReturn(resolution);

		when(results.allowNextAttempt(plan, resolution)).thenReturn(false);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		verify(payments, times(1)).pay(any(), anyString());
		verify(results, never()).complete(any(), any());
		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	private WonbankClaimPayoutResolutionResponse retryAllowedResponse() {
		return new WonbankClaimPayoutResolutionResponse(PAYOUT_ID, 1L,
			WonbankClaimPayoutResolutionResponse.Status.RETRY_ALLOWED, 2L, null);
	}

	@Test
	@DisplayName("지급 성공 후 DB 저장 실패는 통신 장애로 바꾸지 않는다")
	void propagatesResultStoreFailure() {
		Execute plan = stubPlan(false);
		WonbankClaimPayoutResponse response = paymentResponse();

		RuntimeException databaseFailure = new IllegalStateException("지급 결과 저장 실패");

		when(payments.pay(plan.request(), ACCOUNT)).thenReturn(response);

		when(results.complete(plan, response)).thenThrow(databaseFailure);

		assertThatThrownBy(() -> service.executeApproved(CLAIM_ID)).isSameAs(databaseFailure);

		verifyNoInteractions(queries);

		verify(results, never()).defer(any(), anyString(), anyLong());
	}

	@Test
	@DisplayName("선점 인계로 성공 결과를 저장하지 못하면 완료로 응답하지 않는다")
	void doesNotReportPaidWhenLeaseWasLost() {
		Execute plan = stubPlan(false);
		WonbankClaimPayoutResponse response = paymentResponse();

		when(payments.pay(plan.request(), ACCOUNT)).thenReturn(response);

		when(results.complete(plan, response)).thenReturn(false);

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		verifyNoInteractions(queries);
	}

	@Test
	@DisplayName("이미 지급 완료된 건은 원뱅킹을 다시 호출하지 않는다")
	void returnsAlreadyPaid() {
		when(preparations.prepare(CLAIM_ID)).thenReturn(new InsurancePayoutPlan.AlreadyPaid(PAYOUT_ID));

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertPaid(result);

		verifyNoInteractions(payments, queries, results);
	}

	@Test
	@DisplayName("다른 작업자가 선점한 건은 원뱅킹을 호출하지 않는다")
	void waitsForCurrentWorker() {
		when(preparations.prepare(CLAIM_ID)).thenReturn(new InsurancePayoutPlan.Waiting(PAYOUT_ID));

		InsurancePayoutExecutionResult result = service.executeApproved(CLAIM_ID);

		assertConfirming(result);

		verifyNoInteractions(payments, queries, results);
	}

	private Execute stubPlan(boolean recovery) {
		WonbankClaimPayoutRequest request = new WonbankClaimPayoutRequest(PAYOUT_ID, "42", GRANT, AMOUNT);

		Execute plan = new Execute(CLAIM_ID, PAYOUT_ID, LEASE, recovery, request, ACCOUNT);

		when(preparations.prepare(CLAIM_ID)).thenReturn(plan);

		return plan;
	}

	private WonbankClaimPayoutResponse paymentResponse() {
		return new WonbankClaimPayoutResponse(PAYOUT_ID, TRANSACTION, INSURER, ACCOUNT, AMOUNT, "KRW", COMPLETED_AT);
	}

	private WonbankClaimPayoutTransactionResponse transaction(Status status) {
		return new WonbankClaimPayoutTransactionResponse(TRANSACTION, "CLAIM_PAYOUT", "claim-payout:" + PAYOUT_ID,
			INSURER, ACCOUNT, AMOUNT, "KRW", status, null, REQUESTED_AT,
			status == Status.SUCCEEDED ? COMPLETED_AT : null);
	}

	private WonbankCommunicationException timeout() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT);
	}

	private void assertPaid(InsurancePayoutExecutionResult result) {
		assertThat(result.payoutId()).isEqualTo(PAYOUT_ID);

		assertThat(result.status()).isEqualTo(InsurancePayoutExecutionResult.Status.PAID);
	}

	private void assertConfirming(InsurancePayoutExecutionResult result) {
		assertThat(result.payoutId()).isEqualTo(PAYOUT_ID);

		assertThat(result.status()).isEqualTo(InsurancePayoutExecutionResult.Status.CONFIRMING);
	}
}