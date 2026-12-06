package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankPremiumPaymentClient;
import com.wonday.insurance.banking.WonbankPremiumPaymentRequest;
import com.wonday.insurance.banking.WonbankPremiumPaymentResolutionClient;
import com.wonday.insurance.banking.WonbankPremiumPaymentResponse;
import com.wonday.insurance.banking.WonbankPremiumTransactionQueryClient;
import com.wonday.insurance.banking.WonbankPremiumTransactionResponse;
import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 백그라운드 실행 서비스 단위 테스트")
class PremiumPaymentBackgroundServiceTest {

	private static final long MEMBER_ID = 7L;
	private static final long CONTRACT_ID = 42L;
	private static final long BILL_ID = 100L;

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TRANSACTION_REF = "44444444-4444-4444-8444-444444444444";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	private static final String TOKEN = "66666666-6666-4666-8666-666666666666";

	private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-06T10:00:00+09:00");

	@Mock
	private PremiumPaymentPreparationService preparations;

	@Mock
	private WonbankPremiumPaymentResolutionClient resolutions;

	@Mock
	private WonbankPremiumPaymentClient payments;

	@Mock
	private WonbankPremiumTransactionQueryClient queries;

	@Mock
	private PremiumPaymentResultStore results;

	private PremiumPaymentService service;

	@BeforeEach
	void setUp() {
		service = new PremiumPaymentService(preparations, payments, queries, results, resolutions, 30L);
	}

	@Test
	@DisplayName("자동출금 선점 대상이 없으면 원격 호출과 결과 저장을 하지 않는다")
	void skipsAutomaticPaymentWithoutPlan() {
		PremiumPaymentCandidate candidate = candidate();

		when(preparations.prepareAutomatic(candidate)).thenReturn(Optional.empty());

		assertThat(service.payAutomatically(candidate)).isEmpty();

		verify(preparations).prepareAutomatic(candidate);
		verifyNoMoreInteractions(preparations);
		verifyNoInteractions(payments, queries, results);
	}

	@Test
	@DisplayName("결과 확인 선점 대상이 없으면 원격 호출과 결과 저장을 하지 않는다")
	void skipsConfirmationWithoutPlan() {
		PremiumPaymentCandidate candidate = candidate();

		when(preparations.prepareConfirmation(candidate)).thenReturn(Optional.empty());

		assertThat(service.confirm(candidate)).isEmpty();

		verify(preparations).prepareConfirmation(candidate);
		verifyNoMoreInteractions(preparations);
		verifyNoInteractions(payments, queries, results);
	}

	@Test
	@DisplayName("자동출금은 선점 완료 후 원래 요청을 전송하고 성공 결과를 저장한다")
	void executesAutomaticPayment() {
		PremiumPaymentCandidate candidate = candidate();
		Execute plan = plan(false);
		WonbankPremiumPaymentResponse response = payment();
		PremiumBillView paid = view("PAID");

		when(preparations.prepareAutomatic(candidate)).thenReturn(Optional.of(plan));

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenReturn(response);

		when(results.complete(plan, response)).thenReturn(paid);

		assertThat(service.payAutomatically(candidate)).containsSame(paid);

		InOrder order = inOrder(preparations, payments, results);

		order.verify(preparations).prepareAutomatic(candidate);
		order.verify(payments).pay(plan.request(), ACCOUNT_REF);
		order.verify(results).complete(plan, response);

		verifyNoInteractions(queries);
		verifyNoMoreInteractions(preparations, payments, results);
	}

	@Test
	@DisplayName("결과 확인에서 기존 성공 거래를 찾으면 재출금 없이 완료한다")
	void confirmsExistingSuccessWithoutPost() {
		PremiumPaymentCandidate candidate = candidate();
		Execute plan = plan(true);
		WonbankPremiumTransactionResponse transaction = succeededTransaction();
		PremiumBillView paid = view("PAID");

		when(preparations.prepareConfirmation(candidate)).thenReturn(Optional.of(plan));

		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.of(transaction));

		when(results.completeFromQuery(plan, transaction)).thenReturn(paid);

		assertThat(service.confirm(candidate)).containsSame(paid);

		InOrder order = inOrder(preparations, queries, results);

		order.verify(preparations).prepareConfirmation(candidate);
		order.verify(queries).find(plan.request(), ACCOUNT_REF);
		order.verify(results).completeFromQuery(plan, transaction);

		verifyNoInteractions(payments);
		verifyNoMoreInteractions(preparations, queries, results);
	}

	@Test
	@DisplayName("결과 조회가 미발견이면 선점에 저장된 동일 요청을 한 번 재전송한다")
	void resendsOriginalRequestAfterNotFound() {
		PremiumPaymentCandidate candidate = candidate();
		Execute plan = plan(true);
		WonbankPremiumPaymentResponse response = payment();
		PremiumBillView paid = view("PAID");

		when(preparations.prepareConfirmation(candidate)).thenReturn(Optional.of(plan));

		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.empty());

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenReturn(response);

		when(results.complete(plan, response)).thenReturn(paid);

		assertThat(service.confirm(candidate)).containsSame(paid);

		InOrder order = inOrder(preparations, queries, payments, results);

		order.verify(preparations).prepareConfirmation(candidate);
		order.verify(queries).find(plan.request(), ACCOUNT_REF);
		order.verify(payments).pay(plan.request(), ACCOUNT_REF);
		order.verify(results).complete(plan, response);

		verifyNoMoreInteractions(preparations, queries, payments, results);
	}

	@Test
	@DisplayName("결과 조회가 시간 초과이면 재출금하지 않고 다음 확인을 예약한다")
	void defersConfirmationWhenQueryTimesOut() {
		PremiumPaymentCandidate candidate = candidate();
		Execute plan = plan(true);
		PremiumBillView pending = view("CONFIRMING");

		when(preparations.prepareConfirmation(candidate)).thenReturn(Optional.of(plan));

		when(queries.find(plan.request(), ACCOUNT_REF)).thenThrow(timeout());

		when(results.defer(plan, "WONBANK_TIMEOUT", 30L)).thenReturn(pending);

		assertThat(service.confirm(candidate)).containsSame(pending);

		verifyNoInteractions(payments);
		verify(results).defer(plan, "WONBANK_TIMEOUT", 30L);
		verifyNoMoreInteractions(results);
	}

	@Test
	@DisplayName("자동출금 응답이 시간 초과여도 조회에서 성공을 찾으면 완료한다")
	void confirmsAutomaticPaymentAfterTimeout() {
		PremiumPaymentCandidate candidate = candidate();
		Execute plan = plan(false);
		WonbankPremiumTransactionResponse transaction = succeededTransaction();
		PremiumBillView paid = view("PAID");

		when(preparations.prepareAutomatic(candidate)).thenReturn(Optional.of(plan));

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenThrow(timeout());

		when(queries.find(plan.request(), ACCOUNT_REF)).thenReturn(Optional.of(transaction));

		when(results.completeFromQuery(plan, transaction)).thenReturn(paid);

		assertThat(service.payAutomatically(candidate)).containsSame(paid);

		InOrder order = inOrder(payments, queries, results);

		order.verify(payments).pay(plan.request(), ACCOUNT_REF);
		order.verify(queries).find(plan.request(), ACCOUNT_REF);
		order.verify(results).completeFromQuery(plan, transaction);

		verifyNoMoreInteractions(payments, queries, results);
	}

	@Test
	@DisplayName("자동출금 성공 후 로컬 저장 오류는 조회나 추가 출금으로 이어지지 않는다")
	void propagatesAutomaticPaymentStoreFailure() {
		PremiumPaymentCandidate candidate = candidate();
		Execute plan = plan(false);
		WonbankPremiumPaymentResponse response = payment();

		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 저장 실패");

		when(preparations.prepareAutomatic(candidate)).thenReturn(Optional.of(plan));

		when(payments.pay(plan.request(), ACCOUNT_REF)).thenReturn(response);

		when(results.complete(plan, response)).thenThrow(failure);

		assertThatThrownBy(() -> service.payAutomatically(candidate)).isSameAs(failure);

		verifyNoInteractions(queries);
		verify(payments).pay(plan.request(), ACCOUNT_REF);
		verify(results).complete(plan, response);
		verifyNoMoreInteractions(payments, results);
	}

	@Test
	@DisplayName("결과 확인 선점이 실패하면 원격 호출을 하지 않는다")
	void stopsWhenConfirmationPreparationFails() {
		PremiumPaymentCandidate candidate = candidate();

		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 선점 실패");

		when(preparations.prepareConfirmation(candidate)).thenThrow(failure);

		assertThatThrownBy(() -> service.confirm(candidate)).isSameAs(failure);

		verifyNoInteractions(payments, queries, results);
	}

	private PremiumPaymentCandidate candidate() {
		return new PremiumPaymentCandidate(MEMBER_ID, CONTRACT_ID, 1);
	}

	private Execute plan(boolean recovery) {
		WonbankPremiumPaymentRequest request = new WonbankPremiumPaymentRequest(CONTRACT_ID, 1L,
			Long.toString(MEMBER_ID), GRANT_REF, 11_600L);

		return new Execute(MEMBER_ID, BILL_ID, TOKEN, recovery, request, ACCOUNT_REF);
	}

	private WonbankPremiumPaymentResponse payment() {
		return new WonbankPremiumPaymentResponse(CONTRACT_ID, 1L, TRANSACTION_REF, ACCOUNT_REF, INSURER_REF, 11_600L,
			"KRW", NOW);
	}

	private WonbankPremiumTransactionResponse succeededTransaction() {
		return new WonbankPremiumTransactionResponse(TRANSACTION_REF, "PREMIUM", "premium:" + CONTRACT_ID + ":1",
			ACCOUNT_REF, INSURER_REF, 11_600L, "KRW", WonbankPremiumTransactionResponse.Status.SUCCEEDED, null, NOW,
			NOW);
	}

	private PremiumBillView view(String status) {
		boolean paid = "PAID".equals(status);

		return new PremiumBillView(BILL_ID, CONTRACT_ID, 1, 11_600L, "KRW", NOW.minusDays(1), status,
			paid ? TRANSACTION_REF : null, paid ? NOW : null);
	}

	private WonbankCommunicationException timeout() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT);
	}
}