package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankPremiumPaymentClient;
import com.wonday.insurance.banking.WonbankPremiumPaymentException;
import com.wonday.insurance.banking.WonbankPremiumPaymentRequest;
import com.wonday.insurance.banking.WonbankPremiumPaymentResolutionClient;
import com.wonday.insurance.banking.WonbankPremiumPaymentResponse;
import com.wonday.insurance.banking.WonbankPremiumTransactionQueryClient;
import com.wonday.insurance.banking.WonbankPremiumTransactionResponse;
import com.wonday.insurance.banking.WonbankPremiumTransactionResponse.Status;
import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 직접 납부 서비스 단위 테스트")
class PremiumPaymentServiceTest {

	private static final long MEMBER_ID = 7L;
	private static final long CONTRACT_ID = 42L;
	private static final long BILL_ID = 100L;

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TRANSACTION_REF = "44444444-4444-4444-8444-444444444444";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	private static final String TOKEN = "66666666-6666-4666-8666-666666666666";

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	@Mock
	private PremiumPaymentPreparationService preparations;

	@Mock
	private WonbankPremiumPaymentClient payments;

	@Mock
	private WonbankPremiumTransactionQueryClient queries;

	@Mock
	private PremiumPaymentResultStore results;

	@Mock
	private WonbankPremiumPaymentResolutionClient resolutions;

	private PremiumPaymentService service;

	@BeforeEach
	void setUp() {
		service = new PremiumPaymentService(preparations, payments, queries, results, resolutions, 30L);
	}

	@Test
	@DisplayName("이미 납부 완료된 청구는 원격 호출 없이 반환한다")
	void returnsAlreadyPaid() {
		PremiumBillView paid = view("PAID");

		when(preparations.prepare(MEMBER_ID, CONTRACT_ID, 1)).thenReturn(new PremiumPaymentPlan.AlreadyPaid(paid));

		assertThat(pay()).isSameAs(paid);

		verifyNoInteractions(payments, queries, results);
	}

	@Test
	@DisplayName("처리 중인 청구는 추가 실행 없이 현재 상태를 반환한다")
	void returnsWaiting() {
		PremiumBillView waiting = view("CONFIRMING");

		when(preparations.prepare(MEMBER_ID, CONTRACT_ID, 1)).thenReturn(new PremiumPaymentPlan.Waiting(waiting));

		assertThat(pay()).isSameAs(waiting);

		verifyNoInteractions(payments, queries, results);
	}

	@Test
	@DisplayName("최초 납부는 준비 후 POST를 한 번 보내고 성공 결과를 저장한다")
	void paysNewRequest() {
		Execute plan = plan(false);
		WonbankPremiumPaymentResponse response = payment();
		PremiumBillView paid = view("PAID");

		givenPlan(plan);

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenReturn(response);
		when(results.complete(plan, response)).thenReturn(paid);

		assertThat(pay()).isSameAs(paid);

		InOrder order = inOrder(preparations, payments, results);

		order.verify(preparations).prepare(MEMBER_ID, CONTRACT_ID, 1);
		order.verify(payments).pay(plan.request(), ACCOUNT_REF);
		order.verify(results).complete(plan, response);

		verifyNoInteractions(queries);
		verifyNoMoreInteractions(payments, results);
	}

	@Test
	@DisplayName("복구 조회에서 성공을 찾으면 POST 없이 완료한다")
	void recoversExistingSuccess() {
		Execute plan = plan(true);
		WonbankPremiumTransactionResponse transaction = transaction(Status.SUCCEEDED);
		PremiumBillView paid = view("PAID");

		givenPlan(plan);

		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.of(transaction));
		when(results.completeFromQuery(plan, transaction)).thenReturn(paid);

		assertThat(pay()).isSameAs(paid);

		InOrder order = inOrder(queries, results);
		order.verify(queries).find(plan.request(), ACCOUNT_REF);
		order.verify(results).completeFromQuery(plan, transaction);

		verifyNoInteractions(payments);
	}

	@Test
	@DisplayName("복구 조회가 미발견이면 원래 요청으로 POST를 한 번 재전송한다")
	void retriesSameRequestAfterNotFound() {
		Execute plan = plan(true);
		WonbankPremiumPaymentResponse response = payment();
		PremiumBillView paid = view("PAID");

		givenPlan(plan);

		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.empty());
		when(payments.pay(plan.request(), ACCOUNT_REF)).thenReturn(response);
		when(results.complete(plan, response)).thenReturn(paid);

		assertThat(pay()).isSameAs(paid);

		InOrder order = inOrder(queries, payments, results);
		order.verify(queries).find(plan.request(), ACCOUNT_REF);
		order.verify(payments).pay(plan.request(), ACCOUNT_REF);
		order.verify(results).complete(plan, response);

		verifyNoMoreInteractions(queries, payments, results);
	}

	@ParameterizedTest
	@EnumSource(value = WonbankCommunicationException.Reason.class, names = {"TIMEOUT", "INVALID_RESPONSE"})
	@DisplayName("POST 응답을 확인하지 못해도 조회에서 성공을 찾으면 완료한다")
	void confirmsSuccessAfterUncertainPost(WonbankCommunicationException.Reason reason) {
		Execute plan = plan(false);
		WonbankPremiumTransactionResponse transaction = transaction(Status.SUCCEEDED);
		PremiumBillView paid = view("PAID");

		givenPlan(plan);

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenThrow(new WonbankCommunicationException(reason));
		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.of(transaction));
		when(results.completeFromQuery(plan, transaction)).thenReturn(paid);

		assertThat(pay()).isSameAs(paid);

		InOrder order = inOrder(payments, queries, results);
		order.verify(payments).pay(plan.request(), ACCOUNT_REF);
		order.verify(queries).find(plan.request(), ACCOUNT_REF);
		order.verify(results).completeFromQuery(plan, transaction);

		verifyNoMoreInteractions(payments, queries, results);
	}

	@Test
	@DisplayName("POST 충돌 후 조회도 미발견이면 재확인을 예약하고 즉시 재출금하지 않는다")
	void defersConflictWithoutRepeatingPost() {
		Execute plan = plan(false);
		PremiumBillView pending = view("CONFIRMING");

		givenPlan(plan);

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenThrow(
			new WonbankPremiumPaymentException(WonbankPremiumPaymentException.Reason.CONFLICT));
		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.empty());
		when(results.defer(plan, "WONBANK_PREMIUM_CONFLICT", 30L)).thenReturn(pending);
		when(resolutions.resolve(plan.request(), ACCOUNT_REF))
			.thenThrow(new WonbankPremiumPaymentException(
				WonbankPremiumPaymentException.Reason.CONFLICT
			));

		assertThat(pay()).isSameAs(pending);

		verify(payments, times(1)).pay(plan.request(), ACCOUNT_REF);
		verify(queries, times(1)).find(plan.request(), ACCOUNT_REF);
		verify(results).defer(plan, "WONBANK_PREMIUM_CONFLICT", 30L);
		verifyNoMoreInteractions(payments, queries, results);
	}

	@ParameterizedTest
	@EnumSource(value = WonbankPremiumPaymentException.Reason.class,
		names = {"INSUFFICIENT_CASH", "INSUFFICIENT_HONEY", "INSUFFICIENT_FUNDING"})
	void insufficientBalanceDefersWithoutAdvancingAttempt(WonbankPremiumPaymentException.Reason reason) {
		Execute plan = plan(false);
		PremiumBillView pending = view("CONFIRMING");
		givenPlan(plan);
		when(payments.pay(plan.request(), ACCOUNT_REF)).thenThrow(new WonbankPremiumPaymentException(reason));
		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.empty());
		when(results.defer(plan, "WONBANK_PREMIUM_" + reason.name(), 30L)).thenReturn(pending);
		assertThat(pay()).isSameAs(pending);
		verifyNoInteractions(resolutions);
		verify(results).defer(plan, "WONBANK_PREMIUM_" + reason.name(), 30L);
	}

	@Test
	@DisplayName("POST와 조회가 모두 시간 초과이면 재확인을 예약한다")
	void defersWhenPostAndQueryTimeout() {
		Execute plan = plan(false);
		PremiumBillView pending = view("CONFIRMING");

		givenPlan(plan);

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenThrow(timeout());
		when(queries.find(plan.request(), ACCOUNT_REF)).thenThrow(timeout());
		when(results.defer(plan, "WONBANK_TIMEOUT", 30L)).thenReturn(pending);

		assertThat(pay()).isSameAs(pending);

		verify(payments, times(1)).pay(plan.request(), ACCOUNT_REF);
		verify(queries, times(1)).find(plan.request(), ACCOUNT_REF);
		verify(results).defer(plan, "WONBANK_TIMEOUT", 30L);
	}

	@Test
	@DisplayName("복구 조회가 실패하면 POST를 보내지 않는다")
	void doesNotPostWhenRecoveryQueryFails() {
		Execute plan = plan(true);
		PremiumBillView pending = view("CONFIRMING");

		givenPlan(plan);

		when(queries.find(plan.request(), ACCOUNT_REF)).thenThrow(timeout());
		when(results.defer(plan, "WONBANK_TIMEOUT", 30L)).thenReturn(pending);

		assertThat(pay()).isSameAs(pending);

		verifyNoInteractions(payments);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"REQUESTED", "PROCESSING", "FAILED"})
	@DisplayName("조회된 미완료·실패 거래에는 새 POST를 보내지 않는다")
	void defersNonSucceededTransaction(Status status) {
		Execute plan = plan(true);
		WonbankPremiumTransactionResponse transaction = transaction(status);
		PremiumBillView pending = view("CONFIRMING");

		String code = status == Status.FAILED ? "WONBANK_PREMIUM_FAILED" : "WONBANK_PREMIUM_PROCESSING";

		givenPlan(plan);

		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.of(transaction));
		when(results.defer(plan, code, 30L)).thenReturn(pending);

		assertThat(pay()).isSameAs(pending);

		verifyNoInteractions(payments);
		verify(results).defer(plan, code, 30L);
		verifyNoMoreInteractions(results);
	}

	@Test
	@DisplayName("원뱅킹 성공 후 로컬 저장 실패를 원격 실패로 오인하지 않는다")
	void propagatesLocalStoreFailure() {
		Execute plan = plan(false);
		WonbankPremiumPaymentResponse response = payment();

		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 저장 실패");

		givenPlan(plan);

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenReturn(response);
		when(results.complete(plan, response)).thenThrow(failure);

		assertThatThrownBy(this::pay).isSameAs(failure);

		verifyNoInteractions(queries);
		verify(results).complete(plan, response);
		verifyNoMoreInteractions(results);
		verify(payments, times(1)).pay(plan.request(), ACCOUNT_REF);
	}

	@Test
	@DisplayName("조회 성공 결과의 로컬 저장 실패도 재출금으로 이어지지 않는다")
	void propagatesQueryResultStoreFailure() {
		Execute plan = plan(true);
		WonbankPremiumTransactionResponse transaction = transaction(Status.SUCCEEDED);

		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 조회 결과 저장 실패");

		givenPlan(plan);

		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.of(transaction));
		when(results.completeFromQuery(plan, transaction)).thenThrow(failure);

		assertThatThrownBy(this::pay).isSameAs(failure);

		verifyNoInteractions(payments);
		verify(results).completeFromQuery(plan, transaction);
		verifyNoMoreInteractions(results);
	}

	@Test
	@DisplayName("준비 단계가 거절되면 외부 호출과 결과 저장을 하지 않는다")
	void stopsAfterPreparationFailure() {
		PremiumBillingException failure = new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_NOT_DUE",
			"납부 예정일 전입니다.");

		when(preparations.prepare(MEMBER_ID, CONTRACT_ID, 1)).thenThrow(failure);

		assertThatThrownBy(this::pay).isSameAs(failure);

		verifyNoInteractions(payments, queries, results);
	}

	private void givenPlan(Execute plan) {
		when(preparations.prepare(MEMBER_ID, CONTRACT_ID, 1)).thenReturn(plan);
	}

	private PremiumBillView pay() {
		return service.pay(MEMBER_ID, CONTRACT_ID, 1);
	}

	private Execute plan(boolean recovery) {
		return new Execute(MEMBER_ID, BILL_ID, TOKEN, recovery,
			new WonbankPremiumPaymentRequest(CONTRACT_ID, 1L, Long.toString(MEMBER_ID), GRANT_REF, 11_600L),
			ACCOUNT_REF);
	}

	private WonbankPremiumPaymentResponse payment() {
		return new WonbankPremiumPaymentResponse(CONTRACT_ID, 1L, TRANSACTION_REF, ACCOUNT_REF, INSURER_REF, 11_600L,
			"KRW", NOW.atOffset(ZoneOffset.UTC));
	}

	private WonbankPremiumTransactionResponse transaction(Status status) {
		boolean completed = status == Status.SUCCEEDED || status == Status.FAILED;

		return new WonbankPremiumTransactionResponse(TRANSACTION_REF, "PREMIUM", "premium:" + CONTRACT_ID + ":1",
			ACCOUNT_REF, INSURER_REF, 11_600L, "KRW", status, status == Status.FAILED ? "INSUFFICIENT_FUNDS" : null,
			NOW.atOffset(ZoneOffset.UTC), completed ? NOW.atOffset(ZoneOffset.UTC) : null);
	}

	private PremiumBillView view(String status) {
		boolean paid = "PAID".equals(status);

		return new PremiumBillView(BILL_ID, CONTRACT_ID, 1, 11_600L, "KRW", NOW.minusDays(1).atOffset(ZoneOffset.UTC),
			status, paid ? TRANSACTION_REF : null, paid ? NOW.atOffset(ZoneOffset.UTC) : null);
	}

	private WonbankCommunicationException timeout() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT);
	}
}